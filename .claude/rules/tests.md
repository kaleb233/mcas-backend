---
paths:
  - "**/src/test/**"
  - "**/src/testFixtures/**"
  - "**/build.gradle.kts"
  - "web/e2e/**"
  - ".github/**"
---

# Tests

- Backtick-Testnamen in Kotlin dürfen kein `:` enthalten (JVM).
- Ein `@Test` mit Ausdruck-Rumpf (`= withServices { … }`) darf keinen Wert liefern – JUnit überspringt ihn sonst; der
  Build bricht dann ab (`junit.platform.discovery.issue.severity.critical=WARNING`). Abhilfe: `(): Unit = …`.
- `apiTest`-Anfragen mit Geräte-Token brauchen weiter `X-Requested-With: mcas`; der Merge-Header ist `X-Mcas-Merge: fields`.
- animal-sniffer hängt nur `main` an `check`; die Test-Fixtures stehen per `dependsOn` in `core/build.gradle.kts`.
  Seine Deprecation-Warnungen (Gradle 10/11) sind bekannt.
