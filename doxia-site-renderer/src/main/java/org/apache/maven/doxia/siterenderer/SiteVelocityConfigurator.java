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

import javax.inject.Named;
import javax.inject.Singleton;

import java.util.Properties;

import org.apache.velocity.runtime.RuntimeConstants;
import org.codehaus.plexus.velocity.VelocityComponentConfigurator;
import org.eclipse.sisu.Priority;

/**
 * Configures the Velocity engine that renders the documents, the skin templates and the resource conditions.
 *
 * <p>Math on null or non-numeric operands and divisions by zero fail instead of being skipped: Velocity deprecated the
 * lenient mode in 2.5.</p>
 *
 * <p>A configurator of a skin or an extension takes precedence, wherever it is on the class path.</p>
 */
@Singleton
@Named
@Priority(Integer.MIN_VALUE)
class SiteVelocityConfigurator implements VelocityComponentConfigurator {

    @Override
    public void configure(Properties properties) {
        properties.setProperty(RuntimeConstants.STRICT_MATH, "true");
    }
}
