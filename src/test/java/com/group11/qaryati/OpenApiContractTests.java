package com.group11.qaryati;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.group11.qaryati.auth.AppUser;
import com.group11.qaryati.auth.AppUserRepository;
import com.group11.qaryati.auth.SessionService;
import java.io.Reader;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@EnabledIfEnvironmentVariable(named = "QARYATI_TEST_DB_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/qaryati_test_db")
class OpenApiContractTests {
    private static final Path JSON_PATH = Path.of("docs/deliverables/A_API_DOCUMENTATION/openapi.json");
    private static final Path YAML_PATH = Path.of("docs/deliverables/A_API_DOCUMENTATION/openapi.yaml");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static Map<String, Object> jsonSpec;
    private static Map<String, Object> yamlSpec;

    @Autowired MockMvc mvc;
    @Autowired AppUserRepository users;
    @Autowired SessionService sessions;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping;

    @BeforeAll
    static void loadSpecifications() throws Exception {
        jsonSpec = readJson(JSON_PATH);
        try (Reader reader = Files.newBufferedReader(YAML_PATH)) {
            Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(reader);
            yamlSpec = map(loaded, "OpenAPI YAML root");
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) throws Exception {
        QaryatiApplicationTests.database(properties);
    }

    @Test
    void documentedOperationsInBothSpecificationsResolveToSpringHandlers() {
        assertDocumentedOperationsResolve(jsonSpec);
        assertDocumentedOperationsResolve(yamlSpec);
        for (String path : List.of("/villages/search", "/villages/export", "/statistics/overview", "/auth/me",
                "/quality/completeness/localities/{villageId}", "/quality/completeness/summary",
                "/quality/completeness/governorates", "/quality/completeness/localities")) {
            for (String method : methodsFor(jsonSpec, path).keySet()) {
                Map<String, Object> jsonOperation = operation(jsonSpec, path, method);
                Map<String, Object> yamlOperation = operation(yamlSpec, path, method);
                for (String descriptiveField : List.of("summary", "description")) {
                    assertThat(yamlOperation.get(descriptiveField))
                            .as("JSON and YAML %s match for %s %s", descriptiveField, method, path)
                            .isEqualTo(jsonOperation.get(descriptiveField));
                }
                assertThat(yamlOperation.get("parameters"))
                        .as("JSON and YAML request parameters match for %s %s", method, path)
                        .isEqualTo(jsonOperation.get("parameters"));
                assertThat(yamlOperation.get("responses"))
                        .as("JSON and YAML response contracts match for %s %s", method, path)
                        .isEqualTo(jsonOperation.get("responses"));
                assertThat(yamlOperation.get("security"))
                        .as("JSON and YAML security declaration matches for %s %s", method, path)
                        .isEqualTo(jsonOperation.get("security"));
            }
        }
    }

    @Test
    void actualPublicProtectedAndExportResponsesMatchBothOpenApiContracts() throws Exception {
        MvcResult search = mvc.perform(get("/api/v1/villages/search").param("name", "سبسطية").param("page", "0").param("size", "3"))
                .andExpect(status().isOk()).andReturn();
        assertResponseMatchesBoth("/villages/search", "get", search);
        assertThat(search.getResponse().getContentAsString()).contains("سبسطية", "Sebastia");

        MvcResult invalidSearch = mvc.perform(get("/api/v1/villages/search").param("page", "not-a-number"))
                .andExpect(status().isBadRequest()).andReturn();
        assertResponseMatchesBoth("/villages/search", "get", invalidSearch);
        assertSafeProblem(invalidSearch.getResponse());

        MvcResult statistics = mvc.perform(get("/api/v1/statistics/overview"))
                .andExpect(status().isOk()).andReturn();
        assertResponseMatchesBoth("/statistics/overview", "get", statistics);

        MvcResult unauthenticated = mvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized()).andReturn();
        assertResponseMatchesBoth("/auth/me", "get", unauthenticated);

        AppUser user = users.saveAndFlush(new AppUser("openapi-contract@example.test", "Contract User",
                "secret-password-hash-that-must-not-leak", "VERIFIER"));
        String token = sessions.issue(user).accessToken();
        MvcResult currentUser = mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        assertResponseMatchesBoth("/auth/me", "get", currentUser);
        assertThat(currentUser.getResponse().getContentAsString())
                .doesNotContain("password", "passwordHash", "password_hash", "accessToken", "secret-password-hash");

        MvcResult jsonExport = mvc.perform(get("/api/v1/villages/export")
                        .param("format", "json").param("categories", "localities").param("limit", "2"))
                .andExpect(status().isOk()).andReturn();
        assertResponseMatchesBoth("/villages/export", "get", jsonExport);

        MvcResult csvExport = mvc.perform(get("/api/v1/villages/export")
                        .param("format", "csv").param("categories", "localities").param("limit", "2"))
                .andExpect(status().isOk()).andReturn();
        assertResponseMatchesBoth("/villages/export", "get", csvExport);

        MvcResult invalidExport = mvc.perform(get("/api/v1/villages/export").param("format", "xml"))
                .andExpect(status().isBadRequest()).andReturn();
        assertResponseMatchesBoth("/villages/export", "get", invalidExport);
        assertSafeProblem(invalidExport.getResponse());

        MvcResult score = mvc.perform(get("/api/v1/quality/completeness/localities/1")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        assertResponseMatchesBoth("/quality/completeness/localities/{villageId}", "get", score);

        MvcResult qualitySummary = mvc.perform(get("/api/v1/quality/completeness/summary")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        assertResponseMatchesBoth("/quality/completeness/summary", "get", qualitySummary);

        MvcResult governorates = mvc.perform(get("/api/v1/quality/completeness/governorates")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        assertResponseMatchesBoth("/quality/completeness/governorates", "get", governorates);

        MvcResult completenessPage = mvc.perform(get("/api/v1/quality/completeness/localities")
                        .header("Authorization", "Bearer " + token).param("minScore", "0").param("maxScore", "100"))
                .andExpect(status().isOk()).andReturn();
        assertResponseMatchesBoth("/quality/completeness/localities", "get", completenessPage);

        MvcResult invalidCompletenessRange = mvc.perform(get("/api/v1/quality/completeness/localities")
                        .header("Authorization", "Bearer " + token).param("minScore", "80").param("maxScore", "10"))
                .andExpect(status().isBadRequest()).andReturn();
        assertResponseMatchesBoth("/quality/completeness/localities", "get", invalidCompletenessRange);
    }

    private void assertDocumentedOperationsResolve(Map<String, Object> specification) {
        Map<String, Object> paths = child(specification, "paths");
        String prefix = serverPrefix(specification);
        for (var pathEntry : paths.entrySet()) {
            String documentedPath = pathEntry.getKey();
            String fullPath = documentedPath.equals(prefix) || documentedPath.startsWith(prefix + "/")
                    ? documentedPath : prefix + documentedPath;
            String normalizedPath = normalizePath(fullPath);
            Map<String, Object> pathItem = map(pathEntry.getValue(), "path item " + documentedPath);
            for (var methodEntry : pathItem.entrySet()) {
                RequestMethod method;
                try {
                    method = RequestMethod.valueOf(methodEntry.getKey().toUpperCase(java.util.Locale.ROOT));
                } catch (IllegalArgumentException extensionOrNonOperation) {
                    continue;
                }
                boolean mapped = handlerMapping.getHandlerMethods().keySet().stream().anyMatch(mapping ->
                        mappingPathPatterns(mapping).contains(normalizedPath)
                                && (mapping.getMethodsCondition().getMethods().isEmpty()
                                || mapping.getMethodsCondition().getMethods().contains(method)));
                assertThat(mapped).as("documented %s %s resolves to a Spring handler", method, fullPath).isTrue();
            }
        }
    }

    private Set<String> mappingPathPatterns(RequestMappingInfo mapping) {
        return mapping.getPatternValues().stream().map(OpenApiContractTests::normalizePath)
                .collect(java.util.stream.Collectors.toSet());
    }

    private void assertResponseMatchesBoth(String path, String method, MvcResult result) throws Exception {
        assertResponseMatches(jsonSpec, path, method, result);
        assertResponseMatches(yamlSpec, path, method, result);
    }

    private void assertResponseMatches(Map<String, Object> specification, String path, String method, MvcResult result)
            throws Exception {
        Map<String, Object> op = operation(specification, path, method);
        int status = result.getResponse().getStatus();
        Map<String, Object> responses = child(op, "responses");
        Map<String, Object> response = map(responses.get(Integer.toString(status)), "response " + status + " for " + path);
        Map<String, Object> content = child(response, "content");
        String actualMediaType = baseMediaType(result.getResponse().getContentType());
        assertThat(content).as("declared media types for %s %s %d", method, path, status)
                .containsKey(actualMediaType);
        Map<String, Object> media = map(content.get(actualMediaType), "media type " + actualMediaType);
        Object schema = media.get("schema");
        assertThat(schema).as("response schema for %s %s %d", method, path, status).isNotNull();

        JsonNode body;
        if (actualMediaType.endsWith("json")) {
            body = JSON.readTree(result.getResponse().getContentAsByteArray());
        } else {
            body = JSON.valueToTree(result.getResponse().getContentAsString());
        }
        validateSchema(body, map(schema, "response schema"), child(specification, "components"),
                method.toUpperCase(java.util.Locale.ROOT) + " " + path + " response");
        assertDeclaredHeaders(response, result.getResponse(), method + " " + path);
    }

    private static void validateSchema(JsonNode actual, Map<String, Object> schema,
            Map<String, Object> components, String location) {
        Object reference = schema.get("$ref");
        if (reference != null) {
            String ref = reference.toString();
            assertThat(ref).startsWith("#/components/schemas/");
            String name = ref.substring("#/components/schemas/".length());
            schema = map(child(components, "schemas").get(name), "schema reference " + ref);
        }
        if (actual == null || actual.isNull()) {
            assertThat(schema.get("nullable")).as("nullable schema at %s", location).isEqualTo(true);
            return;
        }
        Object typeValue = schema.get("type");
        if (typeValue != null) {
            switch (typeValue.toString()) {
                case "object" -> assertThat(actual.isObject()).as("object at %s", location).isTrue();
                case "array" -> assertThat(actual.isArray()).as("array at %s", location).isTrue();
                case "string" -> assertThat(actual.isTextual()).as("string at %s", location).isTrue();
                case "integer" -> assertThat(actual.isIntegralNumber()).as("integer at %s", location).isTrue();
                case "number" -> assertThat(actual.isNumber()).as("number at %s", location).isTrue();
                case "boolean" -> assertThat(actual.isBoolean()).as("boolean at %s", location).isTrue();
                default -> throw new AssertionError("Unsupported OpenAPI schema type '" + typeValue + "' at " + location);
            }
        }
        if ("date-time".equals(schema.get("format"))) {
            assertThatCode(() -> java.time.OffsetDateTime.parse(actual.asText()))
                    .as("date-time format at %s", location).doesNotThrowAnyException();
        } else if ("date".equals(schema.get("format"))) {
            assertThatCode(() -> java.time.LocalDate.parse(actual.asText()))
                    .as("date format at %s", location).doesNotThrowAnyException();
        }
        if (schema.containsKey("enum")) {
            Collection<?> values = (Collection<?>) schema.get("enum");
            assertThat(values.stream().map(JSON::valueToTree).anyMatch(actual::equals))
                    .as("enum value at %s", location).isTrue();
        }
        if (actual.isObject()) {
            for (Object required : collection(schema.get("required"))) {
                assertThat(actual.has(required.toString())).as("required property %s at %s", required, location).isTrue();
            }
            Map<String, Object> properties = optionalChild(schema, "properties");
            properties.forEach((name, propertySchema) -> {
                if (actual.has(name)) {
                    validateSchema(actual.get(name), map(propertySchema, "property " + name), components,
                            location + "." + name);
                }
            });
        } else if (actual.isArray() && schema.containsKey("items")) {
            Map<String, Object> itemSchema = map(schema.get("items"), "array items at " + location);
            for (int i = 0; i < actual.size(); i++) {
                validateSchema(actual.get(i), itemSchema, components, location + "[" + i + "]");
            }
        }
    }

    private static void assertDeclaredHeaders(Map<String, Object> response, MockHttpServletResponse actual, String location) {
        optionalChild(response, "headers").forEach((name, headerValue) -> {
            String value = actual.getHeader(name);
            assertThat(value).as("declared response header %s at %s", name, location).isNotNull();
            Map<String, Object> header = map(headerValue, "header " + name);
            if (header.containsKey("schema")) {
                Map<String, Object> schema = map(header.get("schema"), "header schema " + name);
                JsonNode headerNode = switch (String.valueOf(schema.get("type"))) {
                    case "integer" -> JSON.valueToTree(Long.parseLong(value));
                    case "number" -> JSON.valueToTree(new java.math.BigDecimal(value));
                    case "boolean" -> JSON.valueToTree(Boolean.parseBoolean(value));
                    default -> JSON.valueToTree(value);
                };
                validateSchema(headerNode, schema, Map.of(),
                        location + " header " + name);
            }
        });
    }

    private static void assertSafeProblem(MockHttpServletResponse response) throws Exception {
        assertThat(baseMediaType(response.getContentType())).isEqualTo("application/problem+json");
        String body = response.getContentAsString();
        JsonNode problem = JSON.readTree(body);
        assertThat(problem.path("detail").asText()).isNotBlank();
        assertThat(body).doesNotContain("Exception", "SQLException", "password_hash", "org.springframework");
    }

    private static String serverPrefix(Map<String, Object> specification) {
        List<?> servers = collection(specification.get("servers")).stream().toList();
        assertThat(servers).isNotEmpty();
        String url = map(servers.get(0), "OpenAPI server").get("url").toString();
        String path = URI.create(url).getPath();
        return path == null || path.isBlank() || path.equals("/") ? "" : path.replaceAll("/$", "");
    }

    private static Map<String, Object> operation(Map<String, Object> specification, String path, String method) {
        String normalizedMethod = method.toLowerCase(java.util.Locale.ROOT);
        Map<String, Object> pathItem = map(child(specification, "paths").get(path), "documented path " + path);
        return map(pathItem.get(normalizedMethod), "documented operation " + normalizedMethod + " " + path);
    }

    private static Map<String, Object> methodsFor(Map<String, Object> specification, String path) {
        return map(child(specification, "paths").get(path), "documented path " + path);
    }

    private static String normalizePath(String path) {
        return path.replaceAll("\\{([^}:]+):[^}]+}", "{$1}");
    }

    private static String baseMediaType(String contentType) {
        assertThat(contentType).isNotNull();
        return MediaType.parseMediaType(contentType).getType() + "/" + MediaType.parseMediaType(contentType).getSubtype();
    }

    private static Map<String, Object> readJson(Path path) throws Exception {
        try (Reader reader = Files.newBufferedReader(path)) {
            @SuppressWarnings("unchecked") Map<String, Object> loaded = JSON.readValue(reader, LinkedHashMap.class);
            return loaded;
        }
    }

    private static Map<String, Object> child(Map<String, Object> parent, String name) {
        return map(parent.get(name), name);
    }

    private static Map<String, Object> optionalChild(Map<String, Object> parent, String name) {
        Object value = parent.get(name);
        return value == null ? Map.of() : map(value, name);
    }

    private static Collection<?> collection(Object value) {
        return value instanceof Collection<?> values ? values : List.of();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value, String location) {
        assertThat(value).as("OpenAPI object at %s", location).isInstanceOf(Map.class);
        return (Map<String, Object>) value;
    }
}
