package org.openfitnessframework.off.checks.inspire.tn.e2e;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openfitnessframework.off.checks.inspire.tn.plugin.PinnedDefinitions;
import org.openfitnessframework.off.core.Validation;
import org.openfitnessframework.off.core.canon.Digests;
import org.openfitnessframework.off.core.canon.Jcs;
import org.openfitnessframework.off.core.definition.DefinitionEntry;
import org.openfitnessframework.off.core.definition.RecordCheck;
import org.openfitnessframework.off.core.definition.ReportContext;
import org.openfitnessframework.off.core.definition.SupportedDefinitions;
import org.openfitnessframework.off.core.eval.EvaluationLimits;
import org.openfitnessframework.off.core.eval.Evaluator;
import org.openfitnessframework.off.core.jose.InMemoryKeyLookup;
import org.openfitnessframework.off.core.jose.P256PublicKey;
import org.openfitnessframework.off.core.jose.ReportVerifier;
import org.openfitnessframework.off.core.jose.VerifiedReport;
import org.openfitnessframework.off.core.json.JsonArray;
import org.openfitnessframework.off.core.json.JsonNumber;
import org.openfitnessframework.off.core.json.JsonObject;
import org.openfitnessframework.off.core.json.JsonString;
import org.openfitnessframework.off.core.json.JsonValue;
import org.openfitnessframework.off.core.json.OffJson;
import org.openfitnessframework.off.core.model.ArtifactRef;
import org.openfitnessframework.off.core.model.AssertionRecord;
import org.openfitnessframework.off.core.model.FitnessDecision;
import org.openfitnessframework.off.core.model.FitnessReport;
import org.openfitnessframework.off.core.value.Timestamps;

/**
 * Verifies and evaluates the end-to-end reports with off-core (PROJ-9 AC-10, AC-11): the signature
 * with the issuer's public key from a JWKS, the report structure, every record against its
 * definition (off-core's record checks, which include each definition's range, required details and
 * indeterminate cases), and the evaluation against the example profile with a trust policy that
 * trusts exactly that key.
 */
final class Reports {

  private static final Path MANIFEST =
      Path.of("src", "main", "resources", "META-INF", "ofe", "plugin-manifest.json");
  private static final Path RESOURCES = Path.of("src", "main", "resources");
  private static final String POLICY_ID = "https://ofe.test.example/policies/e2e";
  private static final String REQUEST_ID = "https://ofe.test.example/evaluations/e2e";
  private static final org.openfitnessframework.off.core.model.Evaluator IDENTITY =
      new org.openfitnessframework.off.core.model.Evaluator(
          "https://ofe.test.example/off-evaluator", "off-core 0.1.0");

  /** The issuer the reports must name. */
  private final String issuer;

  /** The issuer's current key. */
  private final String kid;

  private final P256PublicKey key;

  private Reports(String issuer, String kid, P256PublicKey key) {
    this.issuer = issuer;
    this.kid = kid;
    this.key = key;
  }

  /**
   * The issuer's single key from a JWKS ({@code ofe keys export-jwks} or the OFE's {@code
   * /.well-known/jwks.json}).
   *
   * @param jwks the JWKS bytes
   * @return the verifier for that key, for the issuer of the end-to-end tests
   */
  static Reports fromJwks(byte[] jwks) {
    return fromJwks(jwks, E2e.ISSUER);
  }

  /**
   * The single key of an issuer from a JWKS.
   *
   * @param jwks the JWKS bytes
   * @param issuer the issuer the reports must name
   * @return the verifier for that key
   */
  static Reports fromJwks(byte[] jwks, String issuer) {
    JsonObject set = (JsonObject) OffJson.parse(jwks).value();
    List<JsonValue> keys = ((JsonArray) member(set, "keys")).elements();
    if (keys.size() != 1) {
      throw new AssertionError("the JWKS must hold exactly one key, it holds " + keys.size());
    }
    JsonValue jwk = keys.getFirst();
    return new Reports(
        issuer, text(jwk, "kid"), P256PublicKey.fromCoordinates(text(jwk, "x"), text(jwk, "y")));
  }

  private static JsonValue member(JsonValue object, String name) {
    return Objects.requireNonNull(((JsonObject) object).members().get(name), name);
  }

  private static String text(JsonValue object, String name) {
    return ((JsonString) member(object, name)).value();
  }

  /**
   * The four definitions of this plug-in, as the manifest names them (without definition plug-ins:
   * the manifest declares none).
   *
   * @return the supported definitions
   */
  static SupportedDefinitions definitions() {
    JsonValue manifest = OffJson.parse(E2e.read(MANIFEST)).value();
    List<DefinitionEntry> entries = new ArrayList<>();
    for (JsonValue check : ((JsonArray) member(manifest, "checks")).elements()) {
      for (JsonValue d : ((JsonArray) member(check, "definitions")).elements()) {
        ArtifactRef ref = ArtifactRef.read(member(d, "definition")).value();
        if (!PinnedDefinitions.MAIN.contains(ref)) {
          throw new AssertionError("the manifest names an unpinned definition " + ref.id());
        }
        entries.add(DefinitionEntry.genericOnly(ref, E2e.read(RESOURCES.resolve(text(d, "path")))));
      }
    }
    Validation<SupportedDefinitions> set = SupportedDefinitions.build(entries);
    if (!set.isValid()) {
      throw new AssertionError("the definitions are invalid: " + set.violations());
    }
    return set.value();
  }

  /**
   * Verifies a report: signature, structure (off-core's {@link ReportVerifier}) and every record
   * against its definition.
   *
   * @param jws the report as issued
   * @return the verified report
   * @throws AssertionError with the violations if anything fails
   */
  VerifiedReport verify(byte[] jws) {
    Validation<VerifiedReport> verified =
        ReportVerifier.verify(jws, InMemoryKeyLookup.of(issuer, kid, key));
    if (!verified.isValid()) {
      throw new AssertionError("the report does not verify: " + verified.violations());
    }
    FitnessReport report = verified.value().credential().offReport();
    ReportContext context = ReportContext.of(report);
    SupportedDefinitions definitions = definitions();
    for (AssertionRecord record : report.assertions()) {
      RecordCheck check = definitions.checkRecord(record, context);
      if (check instanceof RecordCheck.Excluded excluded) {
        throw new AssertionError(
            "record "
                + record.id()
                + " ("
                + record.definition().id()
                + ") fails its definition: "
                + excluded.problems());
      }
    }
    return verified.value();
  }

  /**
   * Evaluates a verified report against the example profile with off-core's {@link Evaluator}: a
   * trust policy that trusts exactly the issuer key for the four definitions and the given method,
   * an {@code EvaluationRequest} for the report's subject, and a fixed evaluation time one minute
   * after the report was issued (EC-4).
   *
   * @param jws the report as issued
   * @param verified the verified report
   * @param method the OFE's method ({@code ofe method --ref})
   * @return the decision
   */
  FitnessDecision evaluate(byte[] jws, VerifiedReport verified, ArtifactRef method) {
    FitnessReport report = verified.credential().offReport();
    Instant evaluatedAt = report.issuedAt().plusSeconds(60);
    byte[] profile = E2e.profileBytes();
    ArtifactRef profileRef = E2e.profileRef();
    byte[] policy = trustPolicy(method);
    ArtifactRef policyRef = new ArtifactRef(POLICY_ID, Digests.sha256(policy));
    String reportId = verified.credential().id();
    ArtifactRef reportRef = new ArtifactRef(reportId, Digests.sha256(jws));

    Map<String, JsonValue> request = new LinkedHashMap<>();
    request.put("specVersion", new JsonString("0.3-draft"));
    request.put("type", new JsonString("EvaluationRequest"));
    request.put("id", new JsonString(REQUEST_ID));
    request.put("subject", report.subject().toJson());
    request.put("scope", new JsonObject(Map.of("kind", new JsonString("whole"))));
    request.put("purpose", member(member(OffJson.parse(profile).value(), "purpose"), "id"));
    request.put("profile", profileRef.toJson());
    request.put("trustPolicy", policyRef.toJson());
    request.put("evaluatedAt", new JsonString(Timestamps.format(evaluatedAt)));
    request.put("reportResources", new JsonArray(List.of(reportRef.toJson())));
    byte[] requestBytes = Jcs.write(new JsonObject(request)).value();
    ArtifactRef requestRef = new ArtifactRef(REQUEST_ID, Digests.sha256(requestBytes));

    org.openfitnessframework.off.core.resolve.InMemoryResolver resolver =
        org.openfitnessframework.off.core.resolve.InMemoryResolver.builder()
            .add(REQUEST_ID, requestBytes)
            .add(POLICY_ID, policy)
            .add(E2e.PROFILE_ID, profile)
            .add(reportId, jws)
            .build();
    Evaluator evaluator =
        Evaluator.create(
            resolver, List.of(policyRef), definitions(), EvaluationLimits.DEFAULTS, IDENTITY);
    return evaluator.evaluate(
        requestRef, "https://ofe.test.example/decisions/e2e", evaluatedAt.plusSeconds(1));
  }

  private byte[] trustPolicy(ArtifactRef method) {
    P256PublicKey k = key;
    Map<String, JsonValue> jwk = new LinkedHashMap<>();
    jwk.put("kty", new JsonString("EC"));
    jwk.put("crv", new JsonString("P-256"));
    jwk.put("x", new JsonString(k.x()));
    jwk.put("y", new JsonString(k.y()));
    Map<String, JsonValue> trustedKey = new LinkedHashMap<>();
    trustedKey.put("id", new JsonString(kid));
    trustedKey.put("algorithm", new JsonString("ES256"));
    trustedKey.put("key", new JsonObject(jwk));
    List<JsonValue> definitions = new ArrayList<>();
    PinnedDefinitions.MAIN.stream()
        .sorted(java.util.Comparator.comparing(ArtifactRef::id))
        .forEach(d -> definitions.add(d.toJson()));
    Map<String, JsonValue> issuer = new LinkedHashMap<>();
    issuer.put("issuer", new JsonString(this.issuer));
    issuer.put("keys", new JsonArray(List.of(new JsonObject(trustedKey))));
    issuer.put("allowedDefinitions", new JsonArray(definitions));
    Map<String, JsonValue> policy = new LinkedHashMap<>();
    policy.put("specVersion", new JsonString("0.3-draft"));
    policy.put("type", new JsonString("TrustPolicy"));
    policy.put("id", new JsonString(POLICY_ID));
    policy.put("version", new JsonString("1"));
    policy.put("trustedIssuers", new JsonArray(List.of(new JsonObject(issuer))));
    policy.put("allowedMethods", new JsonArray(List.of(method.toJson())));
    policy.put("maxAssessmentAgeSeconds", new JsonNumber("63072000"));
    return Jcs.write(new JsonObject(policy)).value();
  }

  /**
   * The records of a report as JCS text without their ids, in report order: what the CLI and the
   * service path must agree on (AC-15). Records carry no times or signatures.
   *
   * @param report the verified report
   * @return one JCS text per record
   */
  static List<String> comparableRecords(VerifiedReport report) {
    List<String> records = new ArrayList<>();
    for (AssertionRecord record : report.credential().offReport().assertions()) {
      Map<String, JsonValue> members = new LinkedHashMap<>(record.toJson().members());
      members.remove("id");
      records.add(new String(Jcs.write(new JsonObject(members)).value(), UTF_8));
    }
    return records;
  }
}
