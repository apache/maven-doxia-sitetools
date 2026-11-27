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
import javax.inject.Named;
import javax.inject.Singleton;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.Charset;
import java.nio.file.FileSystemLoopException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.SystemUtils;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.doxia.Doxia;
import org.apache.maven.doxia.parser.ParseException;
import org.apache.maven.doxia.parser.Parser;
import org.apache.maven.doxia.parser.ParserContext;
import org.apache.maven.doxia.parser.manager.ParserNotFoundException;
import org.apache.maven.doxia.parser.module.ParserModule;
import org.apache.maven.doxia.parser.module.ParserModuleManager;
import org.apache.maven.doxia.site.LinkItem;
import org.apache.maven.doxia.site.ModelNamespace;
import org.apache.maven.doxia.site.PathTool;
import org.apache.maven.doxia.site.SiteModel;
import org.apache.maven.doxia.site.skin.ResourceCondition;
import org.apache.maven.doxia.site.skin.SkinModel;
import org.apache.maven.doxia.site.skin.io.xpp3.SkinXpp3Reader;
import org.apache.maven.doxia.siterenderer.SiteRenderingContext.SiteDirectory;
import org.apache.maven.doxia.siterenderer.sink.SiteRendererSink;
import org.apache.maven.doxia.util.XmlValidator;
import org.apache.velocity.Template;
import org.apache.velocity.context.Context;
import org.apache.velocity.exception.ParseErrorException;
import org.apache.velocity.exception.ResourceNotFoundException;
import org.apache.velocity.exception.VelocityException;
import org.apache.velocity.tools.Scope;
import org.apache.velocity.tools.generic.AlternatorTool;
import org.apache.velocity.tools.generic.ClassTool;
import org.apache.velocity.tools.generic.ComparisonDateTool;
import org.apache.velocity.tools.generic.ContextTool;
import org.apache.velocity.tools.generic.ConversionTool;
import org.apache.velocity.tools.generic.DisplayTool;
import org.apache.velocity.tools.generic.EscapeTool;
import org.apache.velocity.tools.generic.FieldTool;
import org.apache.velocity.tools.generic.LinkTool;
import org.apache.velocity.tools.generic.LoopTool;
import org.apache.velocity.tools.generic.MathTool;
import org.apache.velocity.tools.generic.NumberTool;
import org.apache.velocity.tools.generic.RenderTool;
import org.apache.velocity.tools.generic.ResourceTool;
import org.apache.velocity.tools.generic.SortTool;
import org.apache.velocity.tools.generic.XmlTool;
import org.codehaus.plexus.PlexusContainer;
import org.codehaus.plexus.util.xml.XmlStreamReader;
import org.codehaus.plexus.util.xml.pull.XmlPullParserException;
import org.codehaus.plexus.velocity.VelocityComponent;
import org.eclipse.aether.util.version.GenericVersionScheme;
import org.eclipse.aether.version.InvalidVersionSpecificationException;
import org.eclipse.aether.version.Version;
import org.eclipse.aether.version.VersionConstraint;
import org.eclipse.aether.version.VersionScheme;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <p>DefaultSiteRenderer class.</p>
 *
 * @author <a href="mailto:evenisse@codehaus.org">Emmanuel Venisse</a>
 * @author <a href="mailto:vincent.siveton@gmail.com">Vincent Siveton</a>
 * @since 1.0
 */
@Singleton
@Named
public class DefaultSiteRenderer implements Renderer {
    private static final Logger LOGGER = LoggerFactory.getLogger(DefaultSiteRenderer.class);

    /** The version scheme Maven Resolver compares versions with. */
    private static final VersionScheme VERSION_SCHEME = new GenericVersionScheme();

    // ----------------------------------------------------------------------
    // Requirements
    // ----------------------------------------------------------------------

    @Inject
    private VelocityComponent velocity;

    @Inject
    private ParserModuleManager parserModuleManager;

    @Inject
    private Doxia doxia;

    @Inject
    private PlexusContainer plexus;

    @Inject
    private Map<String, ContextCustomizer> contextCustomizers;

    private static final String SKIN_TEMPLATE_LOCATION = "META-INF/maven/site.vm";

    private static final String TOOLS_LOCATION = "META-INF/maven/site-tools.xml";

    /** Template properties that parsers get from their context in another form. */
    private static final Set<String> TEMPLATE_ONLY_PROPERTIES =
            new HashSet<>(Arrays.asList("inputEncoding", "outputEncoding"));

    private static final String DOXIA_SITE_RENDERER_VERSION = getSiteRendererVersion();

    public static final String MERMAID_VERSION;

    static {
        try {
            MERMAID_VERSION = getMavenProjectProperties().getProperty("mermaidVersion");
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load mermaid version from properties", e);
        }
    }

    /**
     * Properties contain some resolved properties from this project's Maven model
     * @return some resolved Maven project properties
     * @throws IOException in case the underlying file could not be accessed
     */
    static Properties getMavenProjectProperties() throws IOException {
        final Properties properties = new Properties();
        try (InputStream input = DefaultSiteRenderer.class.getResourceAsStream("/maven-project.properties")) {
            if (input == null) {
                throw new IOException("Could not find \"/maven-project.properties\" in classpath");
            }
            properties.load(input);
        }
        return properties;
    }

    // ----------------------------------------------------------------------
    // SiteRenderer implementation
    // ----------------------------------------------------------------------

    /** {@inheritDoc} */
    @Override
    public Map<String, DocumentRenderer> locateDocumentFiles(SiteRenderingContext siteRenderingContext)
            throws IOException, RendererException {
        Map<String, DocumentRenderer> files = new LinkedHashMap<>();
        Map<String, String> moduleExcludes = siteRenderingContext.getModuleExcludes();

        // look in every site directory (in general src/site or target/generated-site)
        for (SiteDirectory siteDirectory : siteRenderingContext.getSiteDirectories()) {
            File siteDirectoryPath = siteDirectory.getPath();
            if (siteDirectoryPath.exists()) {
                Collection<ParserModule> modules = parserModuleManager.getParserModules();
                // use every Doxia parser module
                for (ParserModule module : modules) {
                    File moduleBasedir = new File(siteDirectoryPath, module.getSourceDirectory());

                    String excludes = moduleExcludes == null ? null : moduleExcludes.get(module.getParserId());

                    addModuleFiles(
                            siteRenderingContext.getRootDirectory(),
                            siteDirectory,
                            moduleBasedir,
                            module,
                            excludes,
                            files);

                    // the shared directory: every module reads the files with its extensions
                    if (siteRenderingContext.isSharedSourceDirectory()) {
                        addModuleFiles(
                                siteRenderingContext.getRootDirectory(),
                                siteDirectory,
                                new File(siteDirectoryPath, SiteRenderingContext.SHARED_SOURCE_DIRECTORY),
                                module,
                                excludes,
                                files);
                    }
                }
            }
        }

        return files;
    }

    private List<String> filterExtensionIgnoreCase(List<String> fileNames, String extension) {
        List<String> filtered = new LinkedList<>(fileNames);
        for (Iterator<String> it = filtered.iterator(); it.hasNext(); ) {
            String name = it.next();

            // Take care of extension case
            if (!Strings.CI.endsWith(name, extension)) {
                it.remove();
            }
        }
        return filtered;
    }

    /**
     * Populates the files map with {@link DocumentRenderer}s per output name in parameter {@code files} for all files in the moduleBasedir matching the module extensions,
     * taking care of duplicates if needed.
     *
     * @param siteRootDirectory
     * @param siteDirectory
     * @param moduleBasedir
     * @param module
     * @param excludes
     * @param files
     * @throws IOException
     * @throws RendererException
     */
    private void addModuleFiles(
            File siteRootDirectory,
            SiteDirectory siteDirectory,
            File moduleBasedir,
            ParserModule module,
            String excludes,
            Map<String, DocumentRenderer> files)
            throws IOException, RendererException {
        if (!moduleBasedir.exists() || ArrayUtils.isEmpty(module.getExtensions())) {
            return;
        }

        List<String> allFiles = getFileNames(moduleBasedir, "**/*", excludes, false);

        for (String extension : module.getExtensions()) {
            String fullExtension = "." + extension;

            // *.<extension>, including the Velocity templates *.vm.<extension>
            List<String> docs = filterExtensionIgnoreCase(allFiles, fullExtension);

            // *.<extension>.vm
            List<String> velocityFiles = filterExtensionIgnoreCase(allFiles, fullExtension + ".vm");

            docs.addAll(velocityFiles);

            for (String doc : docs) {
                DocumentRenderingContext docRenderingContext = new DocumentRenderingContext(
                        moduleBasedir,
                        doc,
                        module.getParserId(),
                        extension,
                        siteRootDirectory,
                        siteDirectory.getPath(),
                        siteDirectory.getEditableSourceDirectories());

                // TODO: DOXIA-111: we need a general filter here that knows how to alter the context
                if (isVelocityDocument(doc, extension)) {
                    docRenderingContext.setAttribute("velocity", "true");
                }

                if (!checkForDuplicate(docRenderingContext, files, siteDirectory.isSkipDuplicates())) {
                    String key = docRenderingContext.getOutputPath();
                    files.put(key, new DoxiaDocumentRenderer(docRenderingContext));
                }
            }
        }
    }

    @FunctionalInterface
    private interface DuplicateCallback {
        /**
         * Callback for handling duplicate files.
         * @param message
         * @return {@code false} if the duplicate should be ignored, {@code true} otherwise
         * @throws RendererException
         */
        boolean onDuplicate(String message) throws RendererException;
    }

    /**
     * Checks if the newDocRenderingContext clashes with an existing document renderer.
     * This check involves checking for duplicates both case-sensitive and case-insensitive.
     * @param newDocRenderingContext the doc rendering context of a new file
     * @param existingDocumentRenderers the map of already existing renderers
     * @return {@code true} if no duplicates were found, {@code false} otherwise
     * @throws RendererException
     */
    private boolean checkForDuplicate(
            DocumentRenderingContext newDocRenderingContext,
            Map<String, DocumentRenderer> existingDocumentRenderers,
            boolean skipDuplicates)
            throws RendererException {
        DuplicateCallback duplicateCallback = message -> {
            if (skipDuplicates) {
                LOGGER.debug(message + " (ignored due to flag 'skipDuplicates').");
            } else {
                throw new RendererException(message + ".");
            }
            return true;
        };

        DuplicateCallback caseInsensitiveDuplicateCallback = message -> {
            if (SystemUtils.IS_OS_WINDOWS) {
                return duplicateCallback.onDuplicate(message);
            } else {
                if (LOGGER.isWarnEnabled()) {
                    LOGGER.warn(message + " in case a case-insensitive filesystem is used.");
                }
                return false;
            }
        };

        if (!checkForDuplicate(newDocRenderingContext, existingDocumentRenderers::get, duplicateCallback)) {
            // also check for case-insensitive duplicates
            return checkForDuplicate(
                    newDocRenderingContext,
                    key -> existingDocumentRenderers.entrySet().stream()
                            .filter(e -> e.getKey().equalsIgnoreCase(key))
                            .findFirst()
                            .map(Entry::getValue)
                            .orElse(null),
                    caseInsensitiveDuplicateCallback);
        }
        return true;
    }

    private boolean checkForDuplicate(
            DocumentRenderingContext newDocRenderingContext,
            Function<String, DocumentRenderer> lookupFunction,
            DuplicateCallback callback)
            throws RendererException {
        DocumentRenderer originalDocRenderer = lookupFunction.apply(newDocRenderingContext.getOutputPath());
        if (originalDocRenderer != null) {
            DocumentRenderingContext originalDocRenderingContext = originalDocRenderer.getRenderingContext();

            File originalFile =
                    new File(originalDocRenderingContext.getBasedir(), originalDocRenderingContext.getInputPath());

            File newFile = new File(newDocRenderingContext.getBasedir(), newDocRenderingContext.getInputPath());
            String message = "File '" + newFile + "' clashes with existing '" + originalFile + "'";
            return callback.onDuplicate(message);
        }
        return false;
    }

    private static boolean containsHref(List<LinkItem> links, String href) {
        for (LinkItem link : links) {
            if (href.equals(link.getHref())) {
                return true;
            }
        }
        return false;
    }

    /** {@inheritDoc} */
    @Override
    public void render(
            Collection<DocumentRenderer> documents, SiteRenderingContext siteRenderingContext, File outputDirectory)
            throws RendererException, IOException {
        siteRenderingContext.setOutputDirectory(outputDirectory);

        for (DocumentRenderer docRenderer : documents) {
            DocumentRenderingContext docRenderingContext = docRenderer.getRenderingContext();

            File outputFile = new File(outputDirectory, docRenderer.getOutputPath());

            File inputFile = new File(docRenderingContext.getBasedir(), docRenderingContext.getInputPath());

            // a newer source, site descriptor (own or inherited) or skin all change the page
            File skinFile = siteRenderingContext.getSkinFile();
            boolean modified = !outputFile.exists()
                    || (inputFile.lastModified() > outputFile.lastModified())
                    || (siteRenderingContext.getSiteModel().getLastModified() > outputFile.lastModified())
                    || (skinFile != null && skinFile.lastModified() > outputFile.lastModified());

            if (modified || docRenderer.isOverwrite()) {
                if (!outputFile.getParentFile().exists()) {
                    outputFile.getParentFile().mkdirs();
                }

                if (LOGGER.isDebugEnabled()) {
                    LOGGER.debug("Generating " + outputFile);
                }

                Writer writer = null;
                boolean rendered = false;
                try {
                    if (!docRenderer.isExternalReport()) {
                        writer = new OutputStreamWriter(
                                Files.newOutputStream(outputFile.toPath()), siteRenderingContext.getOutputEncoding());
                    }
                    docRenderer.renderDocument(writer, this, siteRenderingContext);
                    rendered = true;
                } finally {
                    IOUtils.closeQuietly(writer);
                    // a partly written page is newer than its source and would be skipped as unchanged next time
                    if (!rendered && writer != null) {
                        Files.deleteIfExists(outputFile.toPath());
                    }
                }
            } else {
                if (LOGGER.isDebugEnabled()) {
                    LOGGER.debug(inputFile + " unchanged, not regenerating...");
                }
            }
        }
    }

    /** {@inheritDoc} */
    @Override
    public void renderDocument(
            Writer writer, DocumentRenderingContext docRenderingContext, SiteRenderingContext siteContext)
            throws RendererException {
        SiteRendererSink sink = new SiteRendererSink(
                docRenderingContext,
                siteContext.getSiteModel() != null ? siteContext.getSiteModel().getMermaid() : null);

        File doc = new File(docRenderingContext.getBasedir(), docRenderingContext.getInputPath());

        Reader reader = null;
        try {
            String resource = doc.getAbsolutePath();

            Parser parser = doxia.getParser(docRenderingContext.getParserId());
            ParserConfigurator configurator = siteContext.getParserConfigurator();
            boolean isConfigured = false;
            if (configurator != null) {
                isConfigured = configurator.configure(docRenderingContext.getParserId(), doc.toPath(), parser);
            }
            if (!isConfigured) {
                // DOXIASITETOOLS-146 don't render comments from source markup
                parser.setEmitComments(false);
                parser.setEmitAnchorsForIndexableEntries(true);
            }

            // TODO: DOXIA-111: the filter used here must be checked generally.
            if (docRenderingContext.getAttribute("velocity") != null) {
                LOGGER.debug("Processing Velocity for " + docRenderingContext.getDoxiaSourcePath());
                try {
                    Context vc = createDocumentVelocityContext(docRenderingContext, siteContext);

                    StringWriter sw = new StringWriter();

                    velocity.getEngine().mergeTemplate(resource, siteContext.getInputEncoding(), vc, sw);

                    String doxiaContent = sw.toString();

                    if (siteContext.getProcessedContentOutput() != null) {
                        // save Velocity processing result, ie the Doxia content that will be parsed after
                        saveVelocityProcessedContent(docRenderingContext, siteContext, doxiaContent);
                    }

                    reader = new StringReader(doxiaContent);
                } catch (VelocityException e) {
                    throw new RendererException(
                            "Error parsing " + docRenderingContext.getDoxiaSourcePath() + " as a Velocity template", e);
                }

                if (parser.getType() == Parser.XML_TYPE && siteContext.isValidate()) {
                    reader = validate(reader, resource);
                }
            } else {
                switch (parser.getType()) {
                    case Parser.XML_TYPE:
                        reader = new XmlStreamReader(doc);
                        if (siteContext.isValidate()) {
                            reader = validate(reader, resource);
                        }
                        break;

                    case Parser.TXT_TYPE:
                    case Parser.UNKNOWN_TYPE:
                    default:
                        reader = new InputStreamReader(
                                Files.newInputStream(doc.toPath()), siteContext.getInputEncoding());
                }
            }

            parser.parse(createParserContext(docRenderingContext, siteContext, doc), reader, sink);
        } catch (ParserNotFoundException e) {
            throw new RendererException("Error getting a parser for '" + doc + "'", e);
        } catch (ParseException e) {
            StringBuilder errorMsgBuilder = new StringBuilder();
            errorMsgBuilder.append("Error parsing '").append(doc).append("'");
            if (e.getLineNumber() > 0) {
                errorMsgBuilder.append(", line ").append(e.getLineNumber());
            }
            throw new RendererException(errorMsgBuilder.toString(), e);
        } catch (IOException e) {
            throw new RendererException("Error while processing '" + doc + "'", e);
        } finally {
            sink.flush();

            sink.close();

            IOUtils.closeQuietly(reader);
        }

        mergeDocumentIntoSite(writer, (DocumentContent) sink, siteContext);
    }

    /**
     * Collects what a parser may want to know about the document and the site,
     * so that it does not have to ask its environment.
     */
    private static ParserContext createParserContext(
            DocumentRenderingContext docRenderingContext, SiteRenderingContext siteContext, File doc) {
        ParserContext.Builder builder = ParserContext.builder()
                .reference(docRenderingContext.getDoxiaSourcePath())
                .sourceFile(doc.toPath().toAbsolutePath())
                .sourceDirectory(docRenderingContext.getBasedir().toPath().toAbsolutePath())
                .outputName(docRenderingContext.getOutputPath());

        if (siteContext.getRootDirectory() != null) {
            builder.rootDirectory(siteContext.getRootDirectory().toPath().toAbsolutePath());
        }
        if (siteContext.getOutputDirectory() != null) {
            builder.outputDirectory(siteContext.getOutputDirectory().toPath().toAbsolutePath());
        }
        if (siteContext.getLocale() != null) {
            builder.locale(siteContext.getLocale());
        }
        if (siteContext.getInputEncoding() != null) {
            builder.inputEncoding(Charset.forName(siteContext.getInputEncoding()));
        }
        if (siteContext.getOutputEncoding() != null) {
            builder.outputEncoding(Charset.forName(siteContext.getOutputEncoding()));
        }

        // the template properties also hold objects for the Velocity templates, such as the Maven project
        Map<String, String> properties = new LinkedHashMap<>();
        if (siteContext.getTemplateProperties() != null) {
            for (Map.Entry<String, ?> property :
                    siteContext.getTemplateProperties().entrySet()) {
                if (property.getValue() instanceof String && !TEMPLATE_ONLY_PROPERTIES.contains(property.getKey())) {
                    properties.put(property.getKey(), (String) property.getValue());
                }
            }
        }
        builder.properties(properties);

        return builder.build();
    }

    private void saveVelocityProcessedContent(
            DocumentRenderingContext docRenderingContext, SiteRenderingContext siteContext, String doxiaContent)
            throws IOException {
        if (!siteContext.getProcessedContentOutput().exists()) {
            siteContext.getProcessedContentOutput().mkdirs();
        }

        // the content as the parser reads it: index.md.vm and index.vm.md -> index.md
        File outputFile = new File(
                siteContext.getProcessedContentOutput(),
                withoutVelocityExtension(docRenderingContext.getInputPath(), docRenderingContext.getExtension()));

        File outputParent = outputFile.getParentFile();
        if (!outputParent.exists()) {
            outputParent.mkdirs();
        }

        Files.write(
                outputFile.toPath(),
                doxiaContent.getBytes(Charset.forName(siteContext.getInputEncoding())),
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING);
    }

    /**
     * Creates a Velocity Context with all generic tools configured wit the site rendering context.
     *
     * @param siteRenderingContext the site rendering context
     * @return a Velocity tools managed context
     */
    protected Context createToolManagedVelocityContext(SiteRenderingContext siteRenderingContext) {
        Locale locale = siteRenderingContext.getLocale();
        String dateFormat = siteRenderingContext.getSiteModel().getPublishDate().getFormat();
        String timeZoneId = siteRenderingContext.getSiteModel().getPublishDate().getTimezone();
        TimeZone timeZone =
                "system".equalsIgnoreCase(timeZoneId) ? TimeZone.getDefault() : TimeZone.getTimeZone(timeZoneId);

        return new SiteVelocityTools()
                .globalProperty("safeMode", Boolean.FALSE)
                .globalProperty("velocityEngine", velocity.getEngine())
                .toolboxProperty(Scope.APPLICATION, "locale", locale)
                .toolboxProperty(Scope.APPLICATION, "scope", Scope.APPLICATION)
                .toolboxProperty(Scope.REQUEST, "scope", Scope.REQUEST)
                .tool(Scope.REQUEST, ContextTool.class)
                .tool(Scope.REQUEST, LinkTool.class)
                .tool(Scope.REQUEST, LoopTool.class)
                .tool(Scope.REQUEST, RenderTool.class)
                .tool(Scope.APPLICATION, AlternatorTool.class)
                .tool(Scope.APPLICATION, ClassTool.class)
                .tool(Scope.APPLICATION, ComparisonDateTool.class, "format", dateFormat, "timezone", timeZone)
                .tool(Scope.APPLICATION, ConversionTool.class, "dateFormat", dateFormat)
                .tool(Scope.APPLICATION, DisplayTool.class)
                .tool(Scope.APPLICATION, EscapeTool.class)
                .tool(Scope.APPLICATION, FieldTool.class)
                .tool(Scope.APPLICATION, MathTool.class)
                .tool(Scope.APPLICATION, NumberTool.class)
                .tool(Scope.APPLICATION, ResourceTool.class, "bundles", new String[] {"site-renderer"})
                .tool(Scope.APPLICATION, SortTool.class)
                .tool(Scope.APPLICATION, XmlTool.class)
                .readAll(TOOLS_LOCATION)
                .createContext();
    }

    /**
     * Create a Velocity Context for a Doxia document, containing every information about rendered document.
     *
     * @param docRenderingContext the document's rendering context (may be {@code null} in which case the context does not contain document-specific information)
     * @param siteRenderingContext the site rendering context
     * @return a Velocity tools managed context
     */
    protected Context createDocumentVelocityContext(
            DocumentRenderingContext docRenderingContext, SiteRenderingContext siteRenderingContext) {
        Context context = createToolManagedVelocityContext(siteRenderingContext);
        if (docRenderingContext != null) {
            // ----------------------------------------------------------------------
            // Data objects
            // ----------------------------------------------------------------------

            context.put("relativePath", docRenderingContext.getRelativePath());

            String currentFilePath = docRenderingContext.getOutputPath();
            context.put("currentFilePath", currentFilePath);
            // TODO Deprecated -- will be removed!
            context.put("currentFileName", currentFilePath);

            String alignedFilePath = PathTool.calculateLink(currentFilePath, docRenderingContext.getRelativePath());
            context.put("alignedFilePath", alignedFilePath);
            // TODO Deprecated -- will be removed!
            context.put("alignedFileName", alignedFilePath);

            for (Map.Entry<String, ContextCustomizer> entry : contextCustomizers.entrySet()) {
                try {
                    LOGGER.debug("Applying Velocity context customizer '" + entry.getKey() + "'");
                    entry.getValue().customizeContext(context, docRenderingContext, siteRenderingContext);
                } catch (Exception e) {
                    LOGGER.warn(
                            "Velocity context customizer '" + entry.getKey()
                                    + "' threw an exception and will be ignored",
                            e);
                }
            }
        }
        SiteModel siteModel = siteRenderingContext.getSiteModel();
        if (docRenderingContext != null
                && siteRenderingContext.isDeriveBreadcrumbsFromMenu()
                && siteModel != null
                && siteModel.getBody() != null) {
            List<LinkItem> derivedBreadcrumbs =
                    MenuBreadcrumbs.derive(siteModel.getMenus(), docRenderingContext.getOutputPath());
            if (!derivedBreadcrumbs.isEmpty()) {
                // the menu trail follows the declared (usually inherited) breadcrumbs, without repeating a link
                List<LinkItem> declared = siteModel.getBody().getBreadcrumbs();
                List<LinkItem> trail = new ArrayList<>(declared);
                for (LinkItem derived : derivedBreadcrumbs) {
                    if (derived.getHref() == null || !containsHref(declared, derived.getHref())) {
                        trail.add(derived);
                    }
                }
                // clone: the site model is shared across all documents of this site rendering,
                // and the derived trail is specific to this one document
                siteModel = siteModel.clone();
                siteModel.getBody().setBreadcrumbs(trail);
            }
        }
        context.put("site", siteModel);
        // TODO Deprecated -- will be removed!
        context.put("decoration", siteModel);

        context.put("locale", siteRenderingContext.getLocale());
        context.put("supportedLocales", Collections.unmodifiableList(siteRenderingContext.getSiteLocales()));

        context.put("publishDate", siteRenderingContext.getPublishDate());

        if (DOXIA_SITE_RENDERER_VERSION != null) {
            context.put("doxiaSiteRendererVersion", DOXIA_SITE_RENDERER_VERSION);
        }

        // Add user properties
        Map<String, ?> templateProperties = siteRenderingContext.getTemplateProperties();

        if (templateProperties != null) {
            for (Map.Entry<String, ?> entry : templateProperties.entrySet()) {
                context.put(entry.getKey(), entry.getValue());
            }
        }

        // ----------------------------------------------------------------------
        // Tools
        // ----------------------------------------------------------------------

        context.put("PathTool", new PathTool());

        context.put("StringUtils", new StringUtils());

        context.put("plexus", plexus);
        return context;
    }

    /**
     * Create a Velocity Context for the site template decorating the document. In addition to all the informations
     * from the document, this context contains data gathered in {@link SiteRendererSink} during document rendering.
     *
     * @param content the document content to be merged into the template
     * @param siteRenderingContext the site rendering context
     * @return a Velocity tools managed context
     */
    protected Context createSiteTemplateVelocityContext(
            DocumentContent content, SiteRenderingContext siteRenderingContext) {
        // first get the context from document
        Context context = createDocumentVelocityContext(content.getRenderingContext(), siteRenderingContext);

        // then add data objects from rendered document

        // Add infos from document
        Collection<String> authors = content.getAuthors();
        if (authors != null && !authors.isEmpty()) {
            context.put("authors", authors);
        } else {
            // use scmModifiedDate (if available) as fallback
            context.put("authors", context.get("scmModifiedAuthor"));
        }

        String shortTitle = content.getTitle();
        context.put("shortTitle", shortTitle);

        String projectTitle = null;
        if (StringUtils.isNotEmpty(siteRenderingContext.getSiteModel().getName())) {
            projectTitle = siteRenderingContext.getSiteModel().getName();
        } else if (siteRenderingContext.getDefaultTitle() != null
                && !siteRenderingContext.getDefaultTitle().isEmpty()) {
            projectTitle = siteRenderingContext.getDefaultTitle();
        }

        StringBuilder title = new StringBuilder();
        if (shortTitle != null && !shortTitle.isEmpty()) {
            title.append(shortTitle);
        }

        if (title.length() > 0 && (projectTitle != null && !projectTitle.isEmpty())) {
            title.append(" \u2013 "); // Symbol Name: En Dash
        }

        if (projectTitle != null && !projectTitle.isEmpty()) {
            title.append(projectTitle);
        }

        context.put("title", title.length() > 0 ? title.toString() : null);

        context.put("headContent", content.getHead());

        context.put("bodyContent", content.getBody());

        // document date (got from Doxia Sink date() API)
        if (content.getDate() != null) {
            context.put("documentDate", content.getDate());
        } else {
            // use scmModifiedDate (if available) as fallback
            context.put("documentDate", context.get("scmModifiedDate"));
        }

        // document rendering context, to get eventual inputPath
        context.put("docRenderingContext", content.getRenderingContext());

        return context;
    }

    public void generateDocument(Writer writer, SiteRendererSink sink, SiteRenderingContext siteRenderingContext)
            throws RendererException {
        mergeDocumentIntoSite(writer, sink, siteRenderingContext);
    }

    /** {@inheritDoc} */
    @Override
    public void mergeDocumentIntoSite(Writer writer, DocumentContent content, SiteRenderingContext siteRenderingContext)
            throws RendererException {
        String templateName = siteRenderingContext.getTemplateName();

        LOGGER.debug("Processing Velocity for template " + templateName + " on "
                + content.getRenderingContext().getDoxiaSourcePath());

        Context context = createSiteTemplateVelocityContext(content, siteRenderingContext);

        ClassLoader old = null;

        if (siteRenderingContext.getTemplateClassLoader() != null) {
            // -------------------------------------------------------------------------
            // If no template classloader was set we'll just use the context classloader
            // -------------------------------------------------------------------------

            old = Thread.currentThread().getContextClassLoader();

            Thread.currentThread().setContextClassLoader(siteRenderingContext.getTemplateClassLoader());
        }

        try {
            Template template;
            String skinId = siteRenderingContext.getSkinId();

            try {
                SkinModel skinModel = siteRenderingContext.getSkinModel();
                String encoding = skinModel == null ? null : skinModel.getEncoding();

                template = encoding == null
                        ? velocity.getEngine().getTemplate(templateName)
                        : velocity.getEngine().getTemplate(templateName, encoding);
            } catch (ParseErrorException pee) {
                throw new RendererException(
                        "Velocity parsing error while reading the site template " + "from " + skinId + " skin", pee);
            } catch (ResourceNotFoundException rnfe) {
                throw new RendererException("Could not find the site template " + "from " + skinId + " skin", rnfe);
            }

            try {
                StringWriter sw = new StringWriter();
                template.merge(context, sw);
                writer.write(sw.toString().replaceAll("\r?\n", System.lineSeparator()));
            } catch (VelocityException ve) {
                throw new RendererException("Velocity error while merging site template.", ve);
            } catch (IOException ioe) {
                throw new RendererException("IO exception while merging site template.", ioe);
            }
        } finally {
            IOUtils.closeQuietly(writer);

            if (old != null) {
                Thread.currentThread().setContextClassLoader(old);
            }
        }
    }

    private SiteRenderingContext createSiteRenderingContext(
            Map<String, ?> attributes, SiteModel siteModel, String defaultTitle, Locale locale) {
        SiteRenderingContext context = new SiteRenderingContext();

        context.setTemplateProperties(attributes);
        context.setLocale(locale);
        context.setSiteModel(siteModel);
        context.setDefaultTitle(defaultTitle);

        return context;
    }

    /** {@inheritDoc} */
    @Deprecated
    @Override
    public SiteRenderingContext createContextForSkin(
            Artifact skin, Map<String, ?> attributes, SiteModel siteModel, String defaultTitle, Locale locale)
            throws IOException, RendererException {
        SiteRenderingContext context =
                createContextForSkin(skin.getFile(), skin.getId(), attributes, siteModel, defaultTitle, locale);
        context.setSkin(skin);
        return context;
    }

    /** {@inheritDoc} */
    @Override
    public SiteRenderingContext createContextForSkin(
            File skinFile,
            String skinId,
            Map<String, ?> attributes,
            SiteModel siteModel,
            String defaultTitle,
            Locale locale)
            throws IOException, RendererException {
        SiteRenderingContext context = createSiteRenderingContext(attributes, siteModel, defaultTitle, locale);

        context.setSkin(skinFile, skinId);

        ZipFile zipFile = getZipFile(skinFile);
        InputStream in = null;

        try {
            if (zipFile.getEntry(SKIN_TEMPLATE_LOCATION) == null) {
                throw new RendererException("Skin does not contain template at " + SKIN_TEMPLATE_LOCATION);
            }
            context.setTemplateName(SKIN_TEMPLATE_LOCATION);
            context.setTemplateClassLoader(
                    new URLClassLoader(new URL[] {skinFile.toURI().toURL()}));

            ZipEntry skinDescriptorEntry = zipFile.getEntry(SkinModel.SKIN_DESCRIPTOR_LOCATION);
            if (skinDescriptorEntry != null) {
                in = zipFile.getInputStream(skinDescriptorEntry);
                byte[] skinDescriptor = IOUtils.toByteArray(in);
                String skinDescriptorContent =
                        IOUtils.toString(new XmlStreamReader(new ByteArrayInputStream(skinDescriptor)));
                if (ModelNamespace.isNewerThan(skinDescriptorContent, "SKIN", ModelNamespace.SKIN_MODEL_VERSION)) {
                    LOGGER.warn("Skin " + skinId + " declares the skin model "
                            + ModelNamespace.declaredVersion(skinDescriptorContent, "SKIN")
                            + ", but this Doxia Sitetools reads the skin model up to "
                            + ModelNamespace.SKIN_MODEL_VERSION
                            + ": elements of the newer model are reported as unknown. Use a maven-site-plugin "
                            + "with a newer Doxia Sitetools, or a skin version made for this one.");
                }

                SkinModel skinModel = new SkinXpp3Reader().read(new ByteArrayInputStream(skinDescriptor));
                context.setSkinModel(skinModel);

                String toolsPrerequisite = skinModel.getPrerequisites() == null
                        ? null
                        : skinModel.getPrerequisites().getDoxiaSitetools();

                Package p = DefaultSiteRenderer.class.getPackage();
                String current = p == null ? null : p.getImplementationVersion();

                if (StringUtils.isNotBlank(toolsPrerequisite)
                        && (current != null)
                        && !matchVersion(current, toolsPrerequisite)) {
                    throw new RendererException("Your current Doxia Sitetools version " + current
                            + " does not match the requirements of the skin (" + toolsPrerequisite
                            + "). In order to fix this choose a skin version that is "
                            + "compatible with this Doxia Sitetools version.");
                }
            }
        } catch (XmlPullParserException e) {
            throw new RendererException(
                    "Failed to parse " + SkinModel.SKIN_DESCRIPTOR_LOCATION + " skin descriptor from " + skinId
                            + " skin",
                    e);
        } finally {
            IOUtils.closeQuietly(in);
            closeZipFile(zipFile);
        }

        return context;
    }

    boolean matchVersion(String current, String prerequisite) throws RendererException {
        try {
            Version v = VERSION_SCHEME.parseVersion(current);
            VersionConstraint constraint = VERSION_SCHEME.parseVersionConstraint(prerequisite);

            boolean matched;
            if (constraint.getRange() == null) {
                // a singular version is a minimum
                matched = constraint.getVersion().compareTo(v) <= 0;
            } else {
                matched = constraint.getRange().containsVersion(v);
            }

            if (LOGGER.isDebugEnabled()) {
                LOGGER.debug("Skin doxia-sitetools prerequisite: " + prerequisite + ", current: " + current
                        + ", matched = " + matched);
            }

            return matched;
        } catch (InvalidVersionSpecificationException e) {
            throw new RendererException("Invalid skin doxia-sitetools prerequisite: " + prerequisite, e);
        }
    }

    /** {@inheritDoc} */
    @Override
    public void copyResources(SiteRenderingContext siteRenderingContext, File outputDirectory) throws IOException {
        // compared as URIs: a Path rejects names that the platform encoding cannot represent
        String outputPath = new File(outputDirectory, ".").toURI().normalize().getPath();
        ZipFile file = getZipFile(siteRenderingContext.getSkinFile());

        Context velocityContext = createDocumentVelocityContext(null, siteRenderingContext);
        Map<String, String> resourceConditions = createResourceConditionsMap(siteRenderingContext.getSkinModel());
        try {
            for (Enumeration<? extends ZipEntry> e = file.entries(); e.hasMoreElements(); ) {
                ZipEntry entry = e.nextElement();

                if (!entry.getName().startsWith("META-INF/")) {
                    File destFile = new File(outputDirectory, entry.getName());
                    if (!destFile.toURI().normalize().getPath().startsWith(outputPath)) {
                        throw new IOException("The skin " + siteRenderingContext.getSkinFile()
                                + " contains a resource outside of the output directory: " + entry.getName());
                    }
                    if (!entry.isDirectory()) {
                        if (destFile.exists()) {
                            // don't override existing content: avoids extra rewrite with same content or extra site
                            // resource
                            continue;
                        }
                        if (!isResourceRelevant(entry.getName(), velocityContext, resourceConditions)) {
                            continue;
                        }
                        destFile.getParentFile().mkdirs();

                        copyFileFromZip(file, entry, destFile);
                    } else {
                        destFile.mkdirs();
                    }
                }
            }
        } finally {
            closeZipFile(file);
        }

        // Copy extra site resources
        for (SiteDirectory siteDirectory : siteRenderingContext.getSiteDirectories()) {
            File resourcesDirectory = new File(siteDirectory.getPath(), "resources");

            if (resourcesDirectory != null && resourcesDirectory.exists()) {
                copyDirectory(resourcesDirectory, outputDirectory);
            }
        }

        // Check for the existence of /css/site.css
        File siteCssFile = new File(outputDirectory, "/css/site.css");
        if (!siteCssFile.exists()) {
            // Create the subdirectory css if it doesn't exist, DOXIA-151
            File cssDirectory = new File(outputDirectory, "/css/");
            boolean created = cssDirectory.mkdirs();
            if (created && LOGGER.isDebugEnabled()) {
                LOGGER.debug("The directory '" + cssDirectory.getAbsolutePath() + "' did not exist. It was created.");
            }

            // If the file is not there - create an empty file, DOXIA-86
            if (LOGGER.isDebugEnabled()) {
                LOGGER.debug(
                        "The file '" + siteCssFile.getAbsolutePath() + "' does not exist. Creating an empty file.");
            }
            Writer writer = null;
            try {
                writer = new OutputStreamWriter(
                        Files.newOutputStream(siteCssFile.toPath()), siteRenderingContext.getOutputEncoding());
                // DOXIA-290...the file should not be 0 bytes.
                writer.write("/* You can override this file with your own styles */");
            } finally {
                IOUtils.closeQuietly(writer);
            }
        }

        if (siteRenderingContext.getSiteModel().getMermaid() != null
                && siteRenderingContext.getSiteModel().getMermaid().getExternalJs() == null) {
            final String name;
            if (siteRenderingContext.getSiteModel().getMermaid().isUseTiny()) {
                // use integrated tiny version of mermaid, which is smaller and faster to load, but has some limitations
                // (e.g. no sequence diagrams)
                name = "/js/mermaid-" + MERMAID_VERSION + ".tiny.min.js";
            } else {
                name = "/js/mermaid-" + MERMAID_VERSION + ".min.js";
            }
            copyFileFromResource(name, new File(outputDirectory, name));
        }
    }

    private static void copyFileFromResource(String name, File destFile) throws IOException {
        destFile.getParentFile().mkdirs();
        try (InputStream in = DefaultSiteRenderer.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalArgumentException("Could not find the resource with name " + name);
            } else {
                try (OutputStream out = new FileOutputStream(destFile)) {
                    IOUtils.copy(in, out);
                }
            }
        }
    }

    private boolean isResourceRelevant(String name, Context velocityContext, Map<String, String> resourceConditions) {
        if (resourceConditions == null || !resourceConditions.containsKey(name)) {
            LOGGER.debug("No condition for resource '{}'", name);
        } else {
            String condition = resourceConditions.get(name);
            LOGGER.debug(
                    "Evaluating condition for resource '{}' with condition '{}'",
                    name,
                    escapeLineBreaksForLogging(condition));
            StringWriter writer = new StringWriter();
            velocity.getEngine().evaluate(velocityContext, writer, "vtl-condition of " + name, condition);
            String result = writer.toString().trim();
            LOGGER.debug("Condition evaluation result: {}", result);
            if (!Boolean.parseBoolean(result)) {
                LOGGER.debug("Excluding resource '{}'", name);
                return false;
            }
        }
        return true;
    }

    private Map<String, String> createResourceConditionsMap(SkinModel skinModel) {
        if (skinModel == null) {
            LOGGER.debug("No skin model provided, so no resource conditions will be applied.");
            return Collections.emptyMap();
        }
        Map<String, String> resourceConditions = new HashMap<>();
        for (ResourceCondition resource : skinModel.getResourceConditions()) {
            if (resource.getVtlCondition() != null
                    && !resource.getVtlCondition().isEmpty()) {
                for (String resourceName : resource.getResourceNames()) {
                    if (resourceConditions.containsKey(resourceName)) {
                        LOGGER.warn(
                                "Multiple conditions found for resource '{}'. Only the first one will be used.",
                                resourceName);
                        continue;
                    }
                    LOGGER.debug(
                            "Adding condition for resource '{}' with condition '{}'",
                            resourceName,
                            escapeLineBreaksForLogging(resource.getVtlCondition()));
                    resourceConditions.put(resourceName, resource.getVtlCondition());
                }
            }
        }
        return resourceConditions;
    }

    private static String escapeLineBreaksForLogging(String input) {
        return input.replaceAll("\\r?\\n", "\\\\n");
    }

    private static void copyFileFromZip(ZipFile file, ZipEntry entry, File destFile) throws IOException {
        FileOutputStream fos = new FileOutputStream(destFile);

        try {
            IOUtils.copy(file.getInputStream(entry), fos);
        } finally {
            IOUtils.closeQuietly(fos);
        }
    }

    /**
     * Copy the directory
     *
     * @param source      source file to be copied
     * @param destination destination file
     * @throws java.io.IOException if any
     */
    protected void copyDirectory(File source, File destination) throws IOException {
        if (source.exists()) {
            for (String name : getFileNames(source, "**/*", null, true)) {
                File sourceFile = new File(source, name);
                File destinationFile = new File(destination, name);

                if (sourceFile.getCanonicalPath().equals(destinationFile.getCanonicalPath())) {
                    continue;
                }
                Files.createDirectories(destinationFile.getParentFile().toPath());
                Files.copy(sourceFile.toPath(), destinationFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                Files.setLastModifiedTime(destinationFile.toPath(), Files.getLastModifiedTime(sourceFile.toPath()));
            }
        }
    }

    private Reader validate(Reader source, String resource) throws ParseException, IOException {
        LOGGER.debug("Validating: " + resource);

        try {
            String content = IOUtils.toString(new BufferedReader(source));

            new XmlValidator().validate(content);

            return new StringReader(content);
        } finally {
            IOUtils.closeQuietly(source);
        }
    }

    /**
     * Whether a document is a Velocity template: {@code index.md.vm}, or {@code index.vm.md}, which editors open as
     * Markdown.
     */
    static boolean isVelocityDocument(String document, String extension) {
        return Strings.CI.endsWith(document, ".vm") || Strings.CI.endsWith(document, ".vm." + extension);
    }

    /**
     * Removes the Velocity extension: {@code index.md.vm} and {@code index.vm.md} give {@code index.md}.
     */
    static String withoutVelocityExtension(String document, String extension) {
        if (Strings.CI.endsWith(document, ".vm")) {
            return document.substring(0, document.length() - ".vm".length());
        }
        if (Strings.CI.endsWith(document, ".vm." + extension)) {
            return document.substring(0, document.length() - (".vm." + extension).length())
                    + '.'
                    + document.substring(document.length() - extension.length());
        }
        return document;
    }

    private static ZipFile getZipFile(File file) throws IOException {
        if (file == null) {
            throw new IOException("Error opening ZipFile: null");
        }

        try {
            // TODO: plexus-archiver, if it could do the excludes
            return new ZipFile(file);
        } catch (ZipException ex) {
            IOException ioe = new IOException("Error opening ZipFile: " + file.getAbsolutePath());
            ioe.initCause(ex);
            throw ioe;
        }
    }

    /**
     * Scans a directory with the same Ant-style pattern semantics as the plexus-utils scanner.
     * When requested, the scanner's default excludes (VCS metadata, editor backups, and so on)
     * are applied in addition to the caller's excludes.
     */
    static List<String> getFileNames(File basedir, String includes, String excludes, boolean addDefaultExcludes)
            throws IOException {
        List<Pattern> includePatterns = compilePatterns(includes);
        List<Pattern> excludePatterns = compilePatterns(excludes);
        if (addDefaultExcludes) {
            for (String pattern : DEFAULT_EXCLUDES) {
                excludePatterns.add(toRegexPattern(pattern));
            }
        }

        Path basePath = basedir.toPath();
        List<String> names = new ArrayList<>();
        // follow directory symbolic links, as the plexus-utils scanner did by default
        Files.walkFileTree(
                basePath, EnumSet.of(FileVisitOption.FOLLOW_LINKS), Integer.MAX_VALUE, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (attrs.isRegularFile()) {
                            String name = basePath.relativize(file).toString().replace(File.separatorChar, '/');
                            if (matchesAny(name, includePatterns) && !matchesAny(name, excludePatterns)) {
                                names.add(name);
                            }
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
                        if (exc instanceof FileSystemLoopException) {
                            // a link back to one of its own ancestors: the files below it are listed by the ancestor
                            LOGGER.warn("Skipping symbolic link loop {}", file);
                            return FileVisitResult.CONTINUE;
                        }
                        throw exc;
                    }
                });
        Collections.sort(names);
        return names;
    }

    private static List<Pattern> compilePatterns(String patterns) {
        List<Pattern> result = new ArrayList<>();
        if (patterns != null) {
            for (String pattern : StringUtils.split(patterns, ",")) {
                // same normalization as the plexus-utils scanner: trimmed, either separator, and a
                // trailing separator meaning everything below that directory
                pattern = pattern.trim().replace('\\', '/');
                if (pattern.isEmpty()) {
                    continue;
                }
                if (pattern.endsWith("/")) {
                    pattern += "**";
                }
                result.add(toRegexPattern(pattern));
            }
        }
        return result;
    }

    private static boolean matchesAny(String name, List<Pattern> patterns) {
        for (Pattern pattern : patterns) {
            if (pattern.matcher(name).matches()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Converts an Ant-style path pattern into a regular expression. {@code **} matches across
     * directory boundaries, {@code *} and {@code ?} match within a single segment.
     */
    private static Pattern toRegexPattern(String antPattern) {
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < antPattern.length(); i++) {
            char c = antPattern.charAt(i);
            if (c == '*') {
                if (i + 1 < antPattern.length() && antPattern.charAt(i + 1) == '*') {
                    i++;
                    if (i + 1 < antPattern.length() && antPattern.charAt(i + 1) == '/') {
                        i++;
                        regex.append("(?:.*/)?");
                    } else {
                        regex.append(".*");
                    }
                } else {
                    regex.append("[^/]*");
                }
            } else if (c == '?') {
                regex.append("[^/]");
            } else {
                if ("\\.[]{}()+-^$|".indexOf(c) >= 0) {
                    regex.append('\\');
                }
                regex.append(c);
            }
        }
        return Pattern.compile(regex.toString());
    }

    private static final String[] DEFAULT_EXCLUDES = {
        "**/*~",
        "**/#*#",
        "**/.#*",
        "**/%*%",
        "**/._*",
        "**/CVS",
        "**/CVS/**",
        "**/RCS",
        "**/RCS/**",
        "**/SCCS",
        "**/SCCS/**",
        "**/vssver.scc",
        "**/project.pj",
        "**/.svn",
        "**/.svn/**",
        "**/.arch-ids",
        "**/.arch-ids/**",
        "**/.bzr",
        "**/.bzr/**",
        "**/.MySCMServerInfo",
        "**/.DS_Store",
        "**/.metadata",
        "**/.metadata/**",
        "**/.hg",
        "**/.hg/**",
        "**/.git",
        "**/.git/**",
        "**/BitKeeper",
        "**/BitKeeper/**",
        "**/ChangeSet",
        "**/ChangeSet/**",
        "**/_darcs",
        "**/_darcs/**",
        "**/.darcsrepo",
        "**/.darcsrepo/**",
        "**/-darcs-backup*",
        "**/.darcs-temp-mail"
    };

    private static void closeZipFile(ZipFile zipFile) {
        try {
            zipFile.close();
        } catch (IOException e) {
            // ignore
        }
    }

    private static String getSiteRendererVersion() {
        InputStream inputStream = DefaultSiteRenderer.class.getResourceAsStream(
                "/META-INF/" + "maven/org.apache.maven.doxia/doxia-site-renderer/pom.properties");
        if (inputStream == null) {
            LOGGER.debug("pom.properties for doxia-site-renderer not found");
        } else {
            Properties properties = new Properties();
            try (InputStream in = inputStream) {
                properties.load(in);
                return properties.getProperty("version");
            } catch (IOException e) {
                LOGGER.debug("Failed to load pom.properties, so Doxia SiteRenderer version will not be available", e);
            }
        }

        return null;
    }
}
