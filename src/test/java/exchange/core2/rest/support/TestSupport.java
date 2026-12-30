/*
 * Copyright 2019-2026 Maksim Zheravin
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package exchange.core2.rest.support;

import jakarta.annotation.PostConstruct;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

public abstract class TestSupport {

    protected static final MediaType APPLICATION_JSON = MediaType.APPLICATION_JSON;

    private final WebApplicationContext webApplicationContext;
    protected final ObjectMapper objectMapper;
    protected MockMvc mockMvc;

    protected TestSupport(WebApplicationContext webApplicationContext, ObjectMapper objectMapper) {
        this.webApplicationContext = webApplicationContext;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void setup() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
    }

    protected String json(Object object) {
        return objectMapper.writeValueAsString(object);
    }
}
