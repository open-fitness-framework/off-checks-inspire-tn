package org.openfitnessframework.off.checks.inspire.tn.e2e;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A test authentication gateway for the job API of {@code ofe serve} (off-engine PROJ-13): an ES256
 * key generated at test time, its JWKS served over plain HTTP on loopback (which the OFE accepts
 * only there), and bearer tokens signed with it. Nothing of it is committed.
 *
 * <p>PROJ-13 uses it as the OFC's gateway too, with the OFC test environment's issuer and audience
 * and its JWKS reachable from a container ({@link #TestGateway(String, String, InetAddress)}).
 */
public final class TestGateway implements AutoCloseable {

  /** The gateway's issuer, as configured in {@code deploy/compose.e2e.yml}. */
  static final String ISSUER = "https://gateway.test.example";

  /** The audience the OFE expects, as configured in {@code deploy/compose.e2e.yml}. */
  static final String AUDIENCE = "https://ofe.test.example/";

  /** The role that may submit jobs, as configured in {@code deploy/compose.e2e.yml}. */
  static final String SUBMIT_ROLE = "ofe:submit";

  private static final String KID = "e2e-gateway";
  private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

  private final String issuer;
  private final String audience;
  private final KeyPair key;
  private final HttpServer server;

  /** Generates the key and serves the JWKS on loopback, for the OFE of {@code compose.e2e.yml}. */
  public TestGateway() {
    this(ISSUER, AUDIENCE, InetAddress.getLoopbackAddress());
  }

  /**
   * Generates the key and serves the JWKS.
   *
   * @param issuer the {@code iss} of the tokens
   * @param audience the {@code aud} of the tokens
   * @param bind the address the JWKS is served on (the wildcard address for a container that
   *     reaches the host as {@code host.docker.internal})
   */
  public TestGateway(String issuer, String audience, InetAddress bind) {
    this.issuer = issuer;
    this.audience = audience;
    try {
      KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
      generator.initialize(new ECGenParameterSpec("secp256r1"));
      key = generator.generateKeyPair();
      byte[] jwks = jwks((ECPublicKey) key.getPublic()).getBytes(UTF_8);
      server = HttpServer.create(new InetSocketAddress(bind, 0), 0);
      server.createContext(
          "/jwks",
          exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, jwks.length);
            try (OutputStream out = exchange.getResponseBody()) {
              out.write(jwks);
            }
          });
      server.start();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * The JWKS URL, on the host's loopback.
   *
   * @return the URL
   */
  public String jwksUrl() {
    return jwksUrl("127.0.0.1");
  }

  /**
   * The JWKS URL with another host name.
   *
   * @param host the host name or address the JWKS is reached by
   * @return the URL
   */
  public String jwksUrl(String host) {
    return "http://" + host + ":" + server.getAddress().getPort() + "/jwks";
  }

  private static String jwks(ECPublicKey publicKey) {
    return "{\"keys\":[{\"kty\":\"EC\",\"crv\":\"P-256\",\"use\":\"sig\",\"alg\":\"ES256\",\"kid\":\""
        + KID
        + "\",\"x\":\""
        + B64.encodeToString(coordinate(publicKey.getW().getAffineX()))
        + "\",\"y\":\""
        + B64.encodeToString(coordinate(publicKey.getW().getAffineY()))
        + "\"}]}";
  }

  /** A P-256 coordinate as exactly 32 big-endian bytes. */
  private static byte[] coordinate(BigInteger value) {
    byte[] bytes = value.toByteArray();
    if (bytes.length == 32) {
      return bytes;
    }
    byte[] fixed = new byte[32];
    int length = Math.min(bytes.length, 32);
    System.arraycopy(bytes, bytes.length - length, fixed, 32 - length, length);
    return fixed;
  }

  /**
   * A bearer token for a subject with the submit role, valid for five minutes.
   *
   * @param subject the subject
   * @return the compact JWS
   */
  public String token(String subject) {
    return token(subject, List.of(SUBMIT_ROLE));
  }

  /**
   * A bearer token for a subject with the given roles (claim {@code roles}), valid for five
   * minutes.
   *
   * @param subject the subject
   * @param roles the roles, possibly none
   * @return the compact JWS
   */
  public String token(String subject, List<String> roles) {
    long now = Instant.now().getEpochSecond();
    String header = "{\"alg\":\"ES256\",\"kid\":\"" + KID + "\",\"typ\":\"JWT\"}";
    String claims =
        "{\"iss\":\""
            + issuer
            + "\",\"aud\":\""
            + audience
            + "\",\"sub\":\""
            + subject
            + "\",\"iat\":"
            + now
            + ",\"exp\":"
            + (now + 300)
            + ",\"roles\":["
            + roles.stream().map(r -> "\"" + r + "\"").collect(Collectors.joining(","))
            + "]}";
    String input =
        B64.encodeToString(header.getBytes(UTF_8))
            + "."
            + B64.encodeToString(claims.getBytes(UTF_8));
    try {
      Signature signature = Signature.getInstance("SHA256withECDSAinP1363Format");
      signature.initSign(key.getPrivate());
      signature.update(input.getBytes(UTF_8));
      byte[] raw = signature.sign();
      return input + "." + B64.encodeToString(Arrays.copyOf(raw, raw.length));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
