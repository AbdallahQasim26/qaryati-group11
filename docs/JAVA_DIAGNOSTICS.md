# Java diagnostics and local IDE configuration

## Java 25 compiler cleanup — 2026-11-26

The Maven parent is Spring Boot 4.1.3 and the language level remains Java 25.
`VillageRepository` expresses its nullable specification parameter with JSpecify.
Criteria stubs use typed mocks, JSON arrays are checked with typed matchers, and
the permit-exhaustion test checks the status, permit count and delegate calls.
The exception classes declare their previous computed serialization IDs.
Unused callback parameters use Java's unnamed parameter syntax (`_`).

The compiler checks use the Maven test classpath for tracked Java sources,
including the benchmark driver. They run `javac --release 25 -Xlint:all -Werror`
and the installed VS Code Java extension's batch JDT compiler with the workspace
preferences. Both compiled all 133 tracked Java sources with zero source
warnings. The supported local IDE source level is Java 25.

To run the full integration suite on a disposable PostgreSQL cluster:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\test-local.ps1
```

Maven `verify` on Spring Boot 4.1.3 ran 306 tests with zero failures, errors or
skips. Local evidence is in `target/java-cleanup-tests.log` and
`target/java-cleanup-javac-all.log`. Maven logged two HTTP 401 responses for
optional repository-prefix metadata. The test JVM also logged Mockito's
dynamic agent loading notice.

## Qais launch/build audit — 2026-11-06

Verified on Qais's computer: Temurin **25.0.5**, Maven Wrapper **3.10.0**,
PostgreSQL **18.6**. `mvn` is absent from PATH; use `.\mvnw.cmd`. The project
still targets Java 25 and Spring Boot 4.1.2; no dependency upgrade was needed.

The previous `ClassNotFoundException` could not be reproduced after Maven
compilation. A direct Java class-loading check using the generated Maven
dependency classpath loaded `com.group11.qaryati.QaryatiApplication`, resolved its
`main(String[])` method and confirmed its code location as this workspace's
`target/classes/`. The isolated integration suite also starts the real application.
This verifies the compiled entry point; it does not claim that the live VS Code
F5 session was exercised against a database.

Two local problems were observed, rather than inferred from the exception alone:

* Maven Central downloads initially failed with `PKIX path building failed`.
  This computer's Windows certificate store succeeded with normal HTTPS validation.
  Local `.mvn/jvm.config` selects `javax.net.ssl.trustStoreType=Windows-ROOT`
  and `javax.net.ssl.trustStore=NONE`. It is excluded through the actual Git
  metadata directory's `info/exclude`, not committed as a cross-platform setting.
  No certificate, global trust configuration or TLS verification was removed.
  See the [Java 25 JSSE guide](https://docs.oracle.com/en/java/javase/25/security/java-secure-socket-extension-jsse-reference-guide.html).
* VS Code's logs show both the root repository and the untracked nested
  `qaryati-group11/` checkout, plus an extension-bundle initialization failure
  involving duplicate `org.objectweb.asm` 9.10.1. The nested checkout is preserved.
  Ignored local `.vscode/settings.json` selects the installed JavaSE-25 runtime
  and excludes the nested checkout from Java import. Its language-server VM
  options retain the extension's default memory/GC settings and select the same
  Windows trust store for Maven import. Extension caches and
  installations were preserved; the existing bundle failure may require a
  VS Code reload and Maven reimport. It is not evidence of a missing source class.

The shared **Run Qaryati** launch now runs the wrapper `compile` task before
debugging and explicitly includes `${workspaceFolder}/target/classes` before
the automatic dependency classpath. The task stops a launch on compilation
failure. Neither that build task nor the class-loading check starts Flyway or
opens the development database. Launch arguments and `.env` handling are retained;
an ordinary F5 launch still uses the developer's configured application settings.
Machine-specific runtime/trust paths remain local. This follows the supported
[VS Code launch/classpath configuration](https://code.visualstudio.com/docs/java/java-debugging).

The earlier diagnostic/cleanup history below is retained as historical evidence.

The canonical project language level is Java **25** in `pom.xml`. Maven and the
local shell used Eclipse Adoptium **25.0.5** during this fix. The installed VS Code
Java extension also includes a JDT compiler capable of Java 25; upgrading Spring
Boot or changing runtime behavior was unnecessary.

The ignored Eclipse project metadata still specified Java 21 in three compiler
preferences and the `JavaSE-21` JRE container. At that level, four unnamed `_`
lambda parameter sites generated syntax errors (seven messages in batch JDT).
Compiling unchanged sources with Java 25 eliminated those errors. The four
parameters now have ordinary names, which also parse at older source levels.
The Maven target remains 25; no preview features were enabled.

Four separate null-analysis warnings came from unbound record accessor method
references: two comparator references in `SharedDataCodec`, one comparator in
`SharedDataService`, and `Table::name` in `SharedTables`. Equivalent explicitly
typed/inferred lambda receivers preserve validation, ordering, generated keys,
SQL table lists and dataset bytes. No warning suppression or null-analysis
configuration downgrade was added. The unused `java.nio.file.*` test import was
removed.

Local, Git-ignored settings were aligned with Maven:

- `.settings/org.eclipse.jdt.core.prefs`: source/compliance/target 25.
- `.classpath`: the Maven-derived JRE container is `JavaSE-25`.
- `.vscode/settings.json`: `java.configuration.runtimes` selects the installed
  `C:\Program Files\Eclipse Adoptium\jdk-25.0.5.8-hotspot` for JavaSE-25.

These machine-specific paths are not added to Git. Each developer should select
their installed JDK 25 using **Java: Configure Java Runtime**, then reimport the
Maven project. If VS Code still displays cached Java 21 diagnostics, use
**Developer: Reload Window** and reimport the Maven project while preserving
the language-server workspace and caches. This does not require starting the
application or connecting to a development database. Do not delete user-level
caches, disable null analysis or enable preview to clear these diagnostics.

Verification uses both Maven `verify` and the actual batch JDT jar bundled with
the installed Red Hat extension, with the workspace null-analysis preferences.
Before/after logs are retained locally in ignored
`target/admin-reset-jdt-before21.log`, `target/admin-reset-jdt-before25.log` and
`target/admin-reset-jdt-after.log`. The final JDT check reported **0 errors, 0
null-safety warnings and 0 unused imports**. It reported **41 warnings for unused
lambda callback parameters** across the full project, including existing JDBC
row indexes and security callbacks. Those parameters are intentionally unused;
they are not converted back to `_` or hidden with suppression. The live VS Code
Problems pane was not directly queried, so cached entries may need the reload
described above even though the same installed compiler passes these checks.

## Repository IDE artifact cleanup

The repository audit on 2026-11-06 distinguished a standalone Eclipse IDE from
VS Code's Eclipse JDT/m2e Java tooling. `.project` contains the Java-language-server
resource filter and m2e/Java builders; `.classpath` contains Maven-derived source
roots, the JavaSE-25 container and Maven dependency container. These generated
files are still useful to the current VS Code import, so they were preserved.
The Java 25/null-analysis compiler preferences and UTF-8 resource preferences
were also preserved, along with all `.vscode` settings and launch configurations.

Only two redundant local preference files were removed:

- `.settings/org.eclipse.jdt.apt.core.prefs`: only `aptEnabled=false`. There are
  no annotation processors in this Maven project; the retained compiler
  preferences already disable annotation processing.
- `.settings/org.eclipse.m2e.core.prefs`: only an empty active-profile list,
  workspace-project resolution enabled and preference version markers. The
  installed m2e `ResolverConfiguration` constructor confirms these defaults;
  no custom profile or dependency-resolution choice was discarded.

Neither file was tracked or referenced by Maven, build/test scripts or VS Code
settings. VS Code can regenerate default metadata during a later import; its
reappearance is expected and remains ignored by Git. There was no `.metadata`
directory in the repository. Ignore rules additionally cover repository-local
Eclipse workspace/recommender/external-builder metadata and generated test APT
output, without deleting anything outside the repository.

Eclipse **Adoptium JDK 25** is the Java runtime distribution, not an obsolete IDE
artifact. It, the Maven Wrapper, dependencies, VS Code extensions, language-server
caches, existing build/test diagnostics, sources, migrations and datasets were
not removed. The `java.import.generatesMetadataFilesAtProjectRoot` option in the
installed extension was inspected, but existing VS Code configuration was left
unchanged rather than changing metadata placement for an already imported project.

Cleanup verification: Maven `compile` and 35 selected non-database tests passed
on Adoptium Java 25.0.5, with zero failures/errors/skips. The tests cover password
policy/cookie helpers, locality parsing, search validation, distance calculations
and mocked Wikidata responses. No application server, PostgreSQL cluster or
migration was started for this cleanup. SHA-256 comparison confirmed all 178
protected source/data/wrapper/VS Code and retained Java metadata files unchanged.
`git diff --check` passed. Mockito's existing dynamic-agent/CDS warnings remain;
no dependency or warning-suppression changes were made. The local verification
log is `target/ide-cleanup-verification.log` (ignored by Git).
