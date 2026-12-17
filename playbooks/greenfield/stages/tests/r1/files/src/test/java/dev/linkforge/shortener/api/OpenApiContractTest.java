package dev.linkforge.shortener.api;

import static org.assertj.core.api.Assertions.assertThat;

import dev.linkforge.shortener.ServiceTest;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.yaml.snakeyaml.Yaml;

/** The approved OpenAPI file and the running controllers must expose exactly the same operations. */
class OpenApiContractTest extends ServiceTest {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    @Test
    @Tag("GF-8")
    void controllersMatchTheApprovedContract() throws IOException {
        assertThat(implemented()).isEqualTo(documented());
    }

    private Set<String> implemented() {
        Set<String> operations = new TreeSet<>();
        mappings.getHandlerMethods().forEach((mapping, handler) -> {
            if (handler.getBeanType().getName().startsWith("dev.linkforge")) {
                mapping.getMethodsCondition().getMethods().forEach(method -> mapping.getPatternValues().forEach(
                        path -> operations.add(method + " " + path.replaceAll("\\{(\\w+):.*}$", "{$1}"))));
            }
        });
        return operations;
    }

    @SuppressWarnings("unchecked")
    private static Set<String> documented() throws IOException {
        Set<String> operations = new TreeSet<>();
        try (Reader reader = Files.newBufferedReader(Path.of("docs/api/openapi.yaml"))) {
            Map<String, Object> api = new Yaml().load(reader);
            ((Map<String, Map<String, Object>>) api.get("paths")).forEach((path, methods) ->
                    methods.keySet().forEach(method -> operations.add(method.toUpperCase() + " " + path)));
        }
        return operations;
    }
}
