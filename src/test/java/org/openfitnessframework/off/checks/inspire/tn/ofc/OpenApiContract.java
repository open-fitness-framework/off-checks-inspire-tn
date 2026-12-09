package org.openfitnessframework.off.checks.inspire.tn.ofc;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.IntNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * The contract of the pinned OFC version: its {@code openapi.yaml}, copied verbatim to {@code
 * src/test/resources/ofc/openapi-<version>.yaml} (PROJ-13 AC-12, AC-13). Checks a request against
 * the operation it calls (the operation exists, required parameters, headers and body are there)
 * and an answer against what that operation declares (the status, the required headers and their
 * schemas, the media type and the body's JSON Schema). Schemas are validated as JSON Schema draft
 * 2020-12, the dialect of OpenAPI 3.1, with {@code $ref}s into the document's {@code components}.
 */
final class OpenApiContract {

  /** The folder of the pinned copy and its record. */
  static final Path DIR = Path.of("src", "test", "resources", "ofc");

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String DIALECT = "https://json-schema.org/draft/2020-12/schema";

  private final JsonNode document;
  private final SchemaRegistry registry =
      SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

  private OpenApiContract(JsonNode document) {
    this.document = document;
  }

  /**
   * The pinned OFC version, from {@code ofc.version} in {@code pom.xml} (a system property of the
   * test run).
   *
   * @return the version
   */
  static String pinnedVersion() {
    String version = System.getProperty("ofc.version");
    if (version == null || version.isBlank()) {
      throw new IllegalStateException("system property ofc.version is not set (pom.xml)");
    }
    return version;
  }

  /**
   * The contract of the pinned OFC version.
   *
   * @return the contract
   */
  static OpenApiContract pinned() {
    return read(DIR.resolve("openapi-" + pinnedVersion() + ".yaml"));
  }

  /**
   * Reads a contract.
   *
   * @param file the OpenAPI document (YAML)
   * @return the contract
   */
  static OpenApiContract read(Path file) {
    try {
      return new OpenApiContract(new YAMLMapper().readTree(Files.readString(file, UTF_8)));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * The operation of a method and path ({@code /v1/artifacts}, without the base path).
   *
   * @param method the HTTP method
   * @param path the path, as requested
   * @return the operation, or {@code null} if the contract has none
   */
  @Nullable JsonNode operation(String method, String path) {
    JsonNode item = pathItem(path);
    if (item == null) {
      return null;
    }
    JsonNode operation = item.get(method.toLowerCase(Locale.ROOT));
    return operation != null && operation.isObject() ? operation : null;
  }

  private @Nullable JsonNode pathItem(String path) {
    String[] actual = path.split("/", -1);
    for (Map.Entry<String, JsonNode> e : document.path("paths").properties()) {
      String[] template = e.getKey().split("/", -1);
      if (template.length != actual.length) {
        continue;
      }
      boolean match = true;
      for (int i = 0; i < template.length && match; i++) {
        boolean variable = template[i].startsWith("{") && template[i].endsWith("}");
        match = variable ? !actual[i].isEmpty() : template[i].equals(actual[i]);
      }
      if (match) {
        return e.getValue();
      }
    }
    return null;
  }

  /**
   * Checks a request.
   *
   * @param method the method
   * @param path the path without the base path
   * @param query the query parameters (decoded), each with its values
   * @param headers the headers, names in lower case
   * @param body the body, empty without one
   * @return what does not match the contract, empty if all does
   */
  List<String> checkRequest(
      String method,
      String path,
      Map<String, List<String>> query,
      Map<String, String> headers,
      byte[] body) {
    List<String> problems = new ArrayList<>();
    String what = method + " " + path;
    JsonNode operation = operation(method, path);
    if (operation == null) {
      problems.add(what + ": no such operation in the OFC's openapi.yaml");
      return problems;
    }
    List<JsonNode> parameters = new ArrayList<>();
    JsonNode item = pathItem(path);
    if (item != null) {
      item.path("parameters").values().forEach(p -> parameters.add(resolve(p)));
    }
    operation.path("parameters").values().forEach(p -> parameters.add(resolve(p)));
    for (JsonNode parameter : parameters) {
      String name = parameter.path("name").asString();
      String in = parameter.path("in").asString();
      List<String> values = query.getOrDefault(name, List.of());
      @Nullable String value =
          switch (in) {
            case "query" -> values.isEmpty() ? null : values.get(0);
            case "header" -> headers.get(name.toLowerCase(Locale.ROOT));
            default -> "";
          };
      if (value == null) {
        if (parameter.path("required").booleanValue(false)) {
          problems.add(what + ": required " + in + " parameter " + name + " is missing");
        }
        continue;
      }
      if (in.equals("query") && values.size() > 1) {
        problems.add(what + ": query parameter " + name + " given twice");
      }
      JsonNode schema = parameter.get("schema");
      if (schema != null && !in.equals("header")) {
        for (String error : validate(schema, scalar(schema, value))) {
          problems.add(what + ": " + in + " parameter " + name + ": " + error);
        }
      }
    }
    JsonNode requestBody = operation.get("requestBody");
    if (requestBody != null) {
      JsonNode content = resolve(requestBody).path("content");
      if (body.length == 0) {
        if (resolve(requestBody).path("required").booleanValue(false)) {
          problems.add(what + ": the required body is missing");
        }
      } else {
        String type = mediaType(headers.get("content-type"));
        JsonNode media = content.get(type);
        if (media == null) {
          problems.add(what + ": body media type " + type + " is not declared");
        } else if (type.endsWith("json")) {
          problems.addAll(validateBody(what + " body", media.path("schema"), body));
        }
      }
    } else if (body.length > 0) {
      problems.add(what + ": a body, but the operation declares none");
    }
    return problems;
  }

  /**
   * Checks an answer.
   *
   * @param method the method of the request
   * @param path the path of the request, without the base path
   * @param status the status
   * @param headers the headers, names in lower case
   * @param body the body
   * @return what does not match the contract, empty if all does
   */
  List<String> checkResponse(
      String method, String path, int status, Map<String, String> headers, byte[] body) {
    List<String> problems = new ArrayList<>();
    String what = method + " " + path + " → " + status;
    JsonNode operation = operation(method, path);
    if (operation == null) {
      problems.add(what + ": no such operation in the OFC's openapi.yaml");
      return problems;
    }
    JsonNode declared = operation.path("responses").get(Integer.toString(status));
    if (declared == null) {
      declared = operation.path("responses").get("default");
    }
    if (declared == null) {
      problems.add(what + ": status not declared for this operation");
      return problems;
    }
    JsonNode response = resolve(declared);
    for (Map.Entry<String, JsonNode> e : response.path("headers").properties()) {
      JsonNode header = resolve(e.getValue());
      String value = headers.get(e.getKey().toLowerCase(Locale.ROOT));
      if (value == null) {
        if (header.path("required").booleanValue(false)) {
          problems.add(what + ": required header " + e.getKey() + " is missing");
        }
        continue;
      }
      JsonNode schema = header.get("schema");
      if (schema != null) {
        for (String error : validate(schema, scalar(schema, value))) {
          problems.add(what + ": header " + e.getKey() + ": " + error);
        }
      }
    }
    JsonNode content = response.get("content");
    if (content == null) {
      if (body.length > 0) {
        problems.add(what + ": a body, but the answer declares none");
      }
      return problems;
    }
    String type = mediaType(headers.get("content-type"));
    JsonNode media = content.get(type);
    if (media == null) {
      problems.add(what + ": media type " + type + " is not declared");
      return problems;
    }
    problems.addAll(validateBody(what, media.path("schema"), body));
    return problems;
  }

  private List<String> validateBody(String what, JsonNode schema, byte[] body) {
    JsonNode instance;
    try {
      instance = JSON.readTree(body);
    } catch (JacksonException e) {
      return List.of(what + ": the body is not JSON");
    }
    List<String> problems = new ArrayList<>();
    for (String error : validate(schema, instance)) {
      problems.add(what + ": " + error);
    }
    return problems;
  }

  /**
   * Validates an instance against a schema of the document.
   *
   * @param schema the schema node (may hold {@code $ref}s into {@code #/components})
   * @param instance the instance
   * @return the errors, empty if valid
   */
  List<String> validate(JsonNode schema, JsonNode instance) {
    ObjectNode root = JSON.createObjectNode();
    root.put("$schema", DIALECT);
    root.putArray("allOf").add(schema.deepCopy());
    root.set("components", document.path("components").deepCopy());
    Schema compiled = registry.getSchema(root);
    List<String> errors = new ArrayList<>();
    for (Error error : compiled.validate(instance)) {
      errors.add(error.toString());
    }
    return errors;
  }

  private static JsonNode scalar(JsonNode schema, String value) {
    if (schema.path("type").asString("").equals("integer")) {
      try {
        return IntNode.valueOf(Integer.parseInt(value.trim()));
      } catch (NumberFormatException e) {
        return StringNode.valueOf(value);
      }
    }
    return StringNode.valueOf(value);
  }

  private JsonNode resolve(JsonNode node) {
    JsonNode current = node;
    for (int i = 0; i < 10 && current.has("$ref"); i++) {
      String ref = current.get("$ref").asString();
      if (!ref.startsWith("#")) {
        throw new IllegalStateException("external $ref in the OFC's openapi.yaml: " + ref);
      }
      current = document.at(ref.substring(1));
      if (current.isMissingNode()) {
        throw new IllegalStateException("unresolved $ref in the OFC's openapi.yaml: " + ref);
      }
    }
    return current;
  }

  private static String mediaType(@Nullable String contentType) {
    if (contentType == null) {
      return "";
    }
    int semicolon = contentType.indexOf(';');
    return (semicolon < 0 ? contentType : contentType.substring(0, semicolon))
        .trim()
        .toLowerCase(Locale.ROOT);
  }
}
