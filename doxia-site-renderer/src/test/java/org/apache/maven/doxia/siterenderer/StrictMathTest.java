/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.maven.doxia.siterenderer;

import javax.inject.Inject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Locale;
import java.util.Properties;

import org.apache.maven.doxia.site.SiteModel;
import org.apache.maven.doxia.siterenderer.SiteRenderingContext.SiteDirectory;
import org.apache.velocity.app.VelocityEngine;
import org.apache.velocity.exception.MathException;
import org.apache.velocity.runtime.RuntimeConstants;
import org.codehaus.plexus.testing.PlexusTest;
import org.codehaus.plexus.velocity.VelocityComponent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.codehaus.plexus.testing.PlexusExtension.getTestFile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks that everything the renderer evaluates uses strict math.
 */
@PlexusTest
class StrictMathTest {

    @Inject
    private SiteRenderer siteRenderer;

    @Inject
    private VelocityComponent velocity;

    @TempDir
    private Path siteDir;

    private static File minimalSkin;

    @BeforeAll
    static void createSkin() throws Exception {
        // not in the temporary directory: rendering leaves the jar open, so Windows cannot delete it
        minimalSkin = getTestFile("target/test-classes/strict-math-skin.jar");
        DefaultSiteRendererTest.createJarFromDirectory(
                getTestFile("src/test/resources/skin-minimal").toPath(), minimalSkin.toPath());
    }

    @Test
    void engineUsesStrictMathAndKeepsDeprecationWarnings() {
        assertEquals(true, velocity.getEngine().getProperty(RuntimeConstants.STRICT_MATH));
        assertEquals(true, velocity.getEngine().getProperty(RuntimeConstants.RUNTIME_DEPRECATION_WARN));
    }

    @Test
    void engineLogsNoStrictMathWarning() {
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        PrintStream original = System.err;
        System.setErr(new PrintStream(log, true));
        try {
            Properties properties = new Properties();
            new SiteVelocityConfigurator().configure(properties);
            new VelocityEngine(properties).init();
        } finally {
            System.setErr(original);
        }
        assertFalse(log.toString().contains("lenient math"), log.toString());
    }

    @Test
    void mathOnNumbersAndStringsIsRendered() throws Exception {
        String html = render("#set( $n = 3 )#set( $m = $n - 1 )Sum $m, text #set( $t = 'a' + $n )$t.");
        assertTrue(html.contains("Sum 2, text a3."), html);
    }

    @Test
    void mathOnNullFailsAndNamesTheDocument() {
        RendererException e =
                assertThrows(RendererException.class, () -> render("#set( $n = $missing + 1 )Result $n."));
        assertTrue(e.getMessage().contains("page.md.vm"), e.getMessage());
        assertInstanceOf(MathException.class, e.getCause());
        assertTrue(e.getCause().getMessage().contains("$missing"), e.getCause().getMessage());
    }

    @Test
    void renderToolUsesStrictMath() throws Exception {
        String html = render("#set( $good = '#set( $n = 1 + 1 )Two $n.' )$render.eval( $good )"
                + "#set( $bad = '#set( $n = $missing + 1 )lenient' )$!render.eval( $bad )");
        assertTrue(html.contains("Two 2."), html);
        assertFalse(html.contains("lenient"), html);
    }

    @Test
    void resourceConditionUsesStrictMath() throws Exception {
        Path source = siteDir.resolve("skin");
        Files.createDirectories(source.resolve("META-INF/maven"));
        Files.createDirectories(source.resolve("js"));
        Files.write(source.resolve("js/a.js"), new byte[] {'a'});
        Files.write(source.resolve("META-INF/maven/site.vm"), new byte[0]);
        Files.write(
                source.resolve("META-INF/maven/skin.xml"),
                ("<skin xmlns='http://maven.apache.org/SKIN/2.1.0'><resource-conditions><resource-condition>"
                                + "<resource-name>js/a.js</resource-name>"
                                + "<vtl-condition>#set( $n = $missing + 1 )true</vtl-condition>"
                                + "</resource-condition></resource-conditions></skin>")
                        .getBytes(StandardCharsets.UTF_8));
        Path skin = siteDir.resolve("skin.jar");
        DefaultSiteRendererTest.createJarFromDirectory(source, skin);

        MathException e = assertThrows(
                MathException.class,
                () -> siteRenderer.copyResources(
                        context(skin.toFile()), siteDir.resolve("output").toFile()));
        assertTrue(e.getMessage().contains("js/a.js"), e.getMessage());
    }

    private String render(String vtl) throws Exception {
        Path markdown = Files.createDirectories(siteDir.resolve("src/markdown"));
        Files.write(markdown.resolve("page.md.vm"), vtl.getBytes(StandardCharsets.UTF_8));
        SiteRenderingContext context = context(minimalSkin);
        context.addSiteDirectory(new SiteDirectory(siteDir.resolve("src").toFile(), true));
        File output = siteDir.resolve("output").toFile();
        siteRenderer.render(siteRenderer.locateDocumentFiles(context).values(), context, output);
        return new String(Files.readAllBytes(output.toPath().resolve("page.html")), StandardCharsets.UTF_8);
    }

    private SiteRenderingContext context(File skin) throws Exception {
        SiteRenderingContext context = siteRenderer.createContextForSkin(
                skin,
                "org.group:artifact:jar:1.1",
                Collections.singletonMap("outputEncoding", "UTF-8"),
                new SiteModel(),
                "title",
                Locale.ROOT);
        context.setRootDirectory(siteDir.toFile());
        return context;
    }
}
