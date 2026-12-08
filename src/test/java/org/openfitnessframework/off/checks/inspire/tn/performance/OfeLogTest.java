package org.openfitnessframework.off.checks.inspire.tn.performance;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** PROJ-15 AC-3: the runner layout's figures from the JSON log of {@code ofe serve}. */
class OfeLogTest {

  private static final String JOB = "7f9e0000-0000-4000-8000-000000000001";
  private static final String OTHER = "7f9e0000-0000-4000-8000-000000000002";

  private static final String LOG =
      """
      {"ts":"2026-12-08T10:00:00.000Z","level":"INFO","event":"service.started","service":"serve","version":"0.2.0","port":8080}
      {"ts":"2026-12-08T10:00:00.100Z","level":"INFO","event":"checks.loaded","checks":4,"registryDigest":"x","checkConfigurationDigest":"y","parallelism":2,"timeoutSeconds":600,"artifactDirectories":1}
      Picked up JAVA_TOOL_OPTIONS: something that is not JSON
      {"ts":"2026-12-08T10:01:00.000Z","level":"INFO","event":"download.started","jobId":"%1$s","file":"a.gml","url":"https://localhost/data/a.gml"}
      {"ts":"2026-12-08T10:01:00.500Z","level":"INFO","event":"download.started","jobId":"%1$s","file":"b.gml","url":"https://localhost/data/b.gml"}
      {"ts":"2026-12-08T10:01:20.000Z","level":"INFO","event":"download.finished","jobId":"%1$s","file":"a.gml","bytes":1000,"durationMs":20000}
      {"ts":"2026-12-08T10:01:42.250Z","level":"INFO","event":"download.finished","jobId":"%1$s","file":"b.gml","bytes":2000,"durationMs":41750}
      {"ts":"2026-12-08T10:01:43.000Z","level":"INFO","event":"download.finished","jobId":"%2$s","file":"c.gml","bytes":5,"durationMs":1}
      {"ts":"2026-12-08T10:01:45.000Z","level":"INFO","event":"runner.worker_started","jobId":"%1$s","source":"plug-in off-checks-inspire-tn.jar","durationMs":1830}
      {"ts":"2026-12-08T10:04:45.000Z","level":"INFO","event":"check.finished","jobId":"%1$s","statement":0,"check":"c1","result":"earl:passed","replaced":"none","durationMs":170123}
      {"ts":"2026-12-08T10:04:45.500Z","level":"INFO","event":"check.finished","jobId":"%1$s","statement":"codelist","check":"c2","result":"completed","replaced":"none","durationMs":90000}
      {"ts":"2026-12-08T10:04:46.000Z","level":"WARN","event":"check.failed","jobId":"%1$s","statement":2,"check":"c3","definition":"d","cause":"WORKER_DIED"}
      {"ts":"2026-12-08T10:04:46.000Z","level":"INFO","event":"check.finished","jobId":"%1$s","statement":2,"check":"c3","result":"error","replaced":"CHECK_FAILED"}
      {"ts":"2026-12-08T10:08:00.000Z","level":"INFO","event":"job.finished","jobId":"%1$s","client":"x","status":"succeeded","durationMs":420000,"statements":4,"reportId":"https://r"}
      """
          .formatted(JOB, OTHER);

  @Test
  void readsTheFiguresOfOneJob() {
    OfeLog log = OfeLog.parse(LOG, JOB);
    assertThat(log.version()).hasValue("0.2.0");
    assertThat(log.downloadSeconds()).isEqualTo(42.25);
    assertThat(log.checkMillis(0, "schema")).isEqualTo(170123);
    assertThat(log.checkMillis(2, "reference")).isEqualTo(-1);
    assertThat(log.checkMillis(1, "codelist")).isEqualTo(90000);
    assertThat(log.workers())
        .containsExactly(new OfeLog.WorkerStart("plug-in off-checks-inspire-tn.jar", 1830));
    assertThat(log.jobStatus()).hasValue("succeeded");
    assertThat(log.jobCode()).isEmpty();
    assertThat(log.tree().toString())
        .contains("ofeParallelism=2", "ofeCheckTimeoutSeconds=600")
        .contains("files=2", "bytes=3000")
        .contains("2=CHECK_FAILED");
  }

  @Test
  void aFailedDownloadAndAFailedJobAreNamed() {
    OfeLog log =
        OfeLog.parse(
            """
            {"ts":"2026-12-08T10:01:00.000Z","event":"download.failed","jobId":"%1$s","file":"a.gml","code":"DOWNLOAD_TOO_LARGE","bytes":1,"durationMs":1}
            {"ts":"2026-12-08T10:01:01.000Z","event":"job.finished","jobId":"%1$s","status":"failed","durationMs":1000,"statements":4,"code":"DOWNLOAD_TOO_LARGE"}
            """
                .formatted(JOB),
            JOB);
    assertThat(log.downloadSeconds()).isEqualTo(-1);
    assertThat(log.jobStatus()).hasValue("failed");
    assertThat(log.jobCode()).hasValue("DOWNLOAD_TOO_LARGE");
    assertThat(log.tree().toString()).contains("a.gml: DOWNLOAD_TOO_LARGE");
  }

  @Test
  void anEmptyLogHasNoFigures() {
    OfeLog log = OfeLog.parse("", null);
    assertThat(log.version()).isEmpty();
    assertThat(log.workers()).isEmpty();
    assertThat(log.tree().toString()).contains("ofeVersion=unknown", "status=not logged");
  }
}
