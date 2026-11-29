# Qaryati on Render and Neon

The Docker entrypoint selects the `render` profile. The existing local runner and port 8081 are independent of this procedure. Use an approved commit on `main` for the Render build and use the same revision to build the operator JAR. Render does not need the local `.env`, database, backups or private files.

## Prepare Render and Neon

| Render setting | Value |
| --- | --- |
| Repository / branch | `AbdallahQasim26/qaryati-group11` / `main` |
| Service / environment | Web Service / Docker |
| Region / plan | Frankfurt / Free |
| Root directory / build context | Repository root |
| Dockerfile / Docker Command | `./Dockerfile` / leave Docker Command empty |
| Health Check Path | `/healthz` |
| Auto-deploy | Disabled |

Use an independent Neon database in AWS Europe Central and choose a dedicated database role with rights to own the schema objects, update the catalog and install `pg_trgm` if the extension is not already installed in the database. The app and the operator tool use a **direct** Neon endpoint. A pooler URL is rejected because Flyway and the import lock depend on a direct connection. Determine the actual PostgreSQL version from the inspection output for your database.

| Environment variable | Value |
| --- | --- |
| `DB_URL` | `jdbc:postgresql://<direct-neon-host>/<database>?sslmode=verify-full&channelBinding=require&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory` |
| `DB_USER` | Dedicated Neon role, entered in Render's Environment settings |
| `DB_PASSWORD` | Matching password, entered in Render's Environment settings |
| `PORT` | `10000`, Render's default web-service port |
| `RENDER_EXTERNAL_URL` | Built-in Render environment variable, for example `https://<service>.onrender.com`. In local proxy rehearsals provide a synthetic HTTPS origin. |
| `APP_BOOTSTRAP_ADMIN_EMAIL`, `APP_BOOTSTRAP_ADMIN_PASSWORD` | Optional temporary setup for the first administrator. |
| `APP_BOOTSTRAP_ENABLED` | Optional. Set `false` after the first administrator has been confirmed. |

Keep the username and password out of the JDBC URL, commands, screenshots, build arguments and source control. The Render profile binds to `0.0.0.0:10000`, uses Tomcat's native proxy handling for transport and client addresses, and uses the Render HTTPS origin for CORS and cookie-session origin checks. Cookies retain `Secure`, `HttpOnly`, `SameSite=Strict` and `Path=/api`. Serve and test the initial release on the Render-provided HTTPS origin. A custom domain requires a separately reviewed origin configuration.

## Examine and initialize the cloud database

Run the operator commands from a trusted workstation with Java 25. The free Render service does not provide a shell. Build and validate the approved commit before entering any database credentials:

```powershell
.\mvnw.cmd -B -ntp '-Dmaven.test.skip=true' '-Dproject.build.outputTimestamp=2026-01-01T00:00:00Z' package
$jar = 'target/qaryati-0.0.1-SNAPSHOT.jar'
$job = @('-Dloader.main=com.group11.qaryati.locality.CloudCatalogCli','-cp',$jar,
         'org.springframework.boot.loader.launch.PropertiesLauncher')
$snapshot = 'data/shared/public.json'
$approved = '85ff54b3c372a37f9326ecee0d153d38609b67bbaa5d4dfcf40032511e76cc3f'
if ((Get-FileHash -Algorithm SHA256 -LiteralPath $snapshot).Hash.ToLowerInvariant() -cne $approved) {
    throw 'Reviewed catalog checksum mismatch'
}
& java @job verify $snapshot
if ($LASTEXITCODE -ne 0) { throw 'Catalog or packaged asset verification failed' }
```

After authorization, continue in the same PowerShell session so it retains `$job`, `$snapshot` and `$approved`. Enter the direct hostname and database from the Neon Console separately from the credentials. The example uses Neon's default port 5432. For another port, add it to the JDBC authority and the expected target.

```powershell
$neonHost = Read-Host 'Direct Neon hostname'
$neonDatabase = Read-Host 'Neon database name'
$expectedTarget = "$neonHost/$neonDatabase"
$env:DB_URL = "jdbc:postgresql://${expectedTarget}?sslmode=verify-full&channelBinding=require&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory"
$env:DB_USER = Read-Host 'Neon database role'
$env:DB_PASSWORD = [Net.NetworkCredential]::new('', (Read-Host 'Neon password' -AsSecureString)).Password
& java @job diagnose $expectedTarget
if ($LASTEXITCODE -ne 0) { throw 'Cloud JDBC diagnosis failed' }
& java @job inspect $expectedTarget
if ($LASTEXITCODE -ne 0) { throw 'Cloud inspection failed' }
```

`diagnose` and `inspect` use the JAR's bundled pgJDBC driver in a read-only database session. `diagnose` verifies the connection, database identity, role capabilities and Flyway history. `inspect` also prints public counts and indicates whether protected tables have rows. A fresh database reports `history version=none` and the packaged migrations as pending without creating a history table. `PostgreSQL backend TLS` describes the database backend's own connection. pgJDBC enforces `verify-full` and required channel binding for the client connection to Neon independently.

On failure, use the phase, category, exception and SQLState printed by the CLI. The PostgreSQL and driver messages are withheld because they may include a username, host or connection details. The operator CLI allows up to 8 seconds for socket connect and 20 seconds for login. For a timeout or unavailable compute, check the endpoint state and rerun the read-only check after Neon resumes. For an existing database, confirm the expected catalog and migration history and take a backup first. Stop on an unexpected schema, failed or unknown migration, or mismatched database. After reviewing the output, run:

```powershell
& java @job migrate $expectedTarget
if ($LASTEXITCODE -ne 0) { throw 'Migration or checksum validation failed' }
& java @job preview $expectedTarget $snapshot target/cloud-preview.json
if ($LASTEXITCODE -ne 0) { throw 'Review the cloud conflict report before proceeding' }
```

Review `target/cloud-preview.json` and the proposed operations. Use new report filenames for later runs. An explicit approval is required to write the reviewed bytes:

```powershell
& java @job apply $expectedTarget $snapshot target/cloud-applied.json $approved
if ($LASTEXITCODE -ne 0) { throw 'Inspect the database and report before retrying' }
& java @job preview $expectedTarget $snapshot target/cloud-repeat-preview.json
if ($LASTEXITCODE -ne 0) { throw 'Repeat preview found a conflict' }
Remove-Item Env:DB_URL,Env:DB_USER,Env:DB_PASSWORD
```

Close that PowerShell session if inspection, review or import stops early, so its process environment does not retain the database credentials.

A clean initialization through V22 imports 156 localities (53 West Bank, 31 Gaza and 72 in the 1948 region), 150 verified centres, and 103 photo rows. The JAR additionally contains the two older authored covers. Expect exactly 3,558 unchanged rows in the repeat preview on a clean target without subsequent edits. Use the [data import report](DATA_IMPORT_REPORT.md) for the published population, heritage and facility counts. The import uses the existing V3 table allowlist, transaction and locking protocol. It skips identical records and stops on divergence. Accounts, sessions, requests and review history are outside the snapshot. The Render process validates migrations on startup, while the operator explicitly migrates and imports.

## Verify the container on a machine with Docker

Build from the repository root and check the configured runtime user. Run the image only with an authorized, initialized, isolated database and with `DB_URL`, `DB_USER` and `DB_PASSWORD` supplied to the command's environment. The hostname and certificate must satisfy the same checks as in production.

```powershell
docker build --platform linux/amd64 --tag qaryati:release .
docker image inspect qaryati:release --format '{{.Config.User}}'
# Expected user: 10001:10001
docker run --rm --name qaryati-release-check --memory=512m --cpus=0.1 `
  --publish 127.0.0.1:10000:10000 --env PORT=10000 `
  --env DB_URL --env DB_USER --env DB_PASSWORD `
  --env RENDER_EXTERNAL_URL=https://fixture.onrender.com qaryati:release
```

From a second terminal, query `http://127.0.0.1:10000/healthz` and inspect resource use with `docker stats --no-stream qaryati-release-check`. Use the Render HTTPS URL for browser-session verification after deployment.

## First deployment and evaluation

1. Set the Render variables and health path, then select **Manual Deploy** for the reviewed commit. The profile validates the migration history before it serves traffic. Check `https://<service>.onrender.com/healthz` for HTTP 200 and a minimal `{"status":"UP"}` response. An unavailable database returns a non-success health status. The endpoint exposes no dependency details.
2. To create the first administrator, set the two bootstrap variables before startup and use a new email with a strong unique password. The transactional bootstrap runs only when no ADMIN exists. An already registered email is protected from automatic promotion. Once login succeeds, remove both temporary variables, set `APP_BOOTSTRAP_ENABLED=false`, and manually redeploy.
3. For evaluation use separate accounts. Register a VISITOR normally, then use the Admin dashboard to assign EDITOR and VERIFIER to two different evaluator accounts. Assign ADMIN only to an authorized separate evaluator. Share individual credentials securely and deactivate temporary accounts after evaluation. Demonstrate evidence submission with the editor and independent approval or rejection with the verifier.
4. Verify HTTPS sign-in and session cookies with browser developer tools, the public catalog, images and credits, the Arabic vector maps and boundaries, and the contribution and moderation workflow. The runtime serves shipped JPEGs and stores application data in PostgreSQL. The current contribution flow records sources and proposals and has no persistent runtime upload directory.

## Redeploy, back up and roll back

For an existing database, take a backup before migrations or a V3 update. Use `pg_dump` of the same or newer major version as the server. Run the following PowerShell 7 block in a separate session and choose a new path on encrypted storage outside the repository. Use a trusted CA bundle to verify the direct endpoint.

```powershell
$env:PGHOST = Read-Host 'Direct Neon hostname'
$env:PGDATABASE = Read-Host 'Neon database name'
$env:PGUSER = Read-Host 'Authorized backup role' -MaskInput
$env:PGPASSWORD = Read-Host 'Backup role password' -MaskInput
$env:PGPORT = '5432'
$env:PGSSLMODE = 'verify-full'
$env:PGCHANNELBINDING = 'require'
$env:PGSSLROOTCERT = Read-Host 'Path to trusted CA bundle'
$backup = Read-Host 'New absolute backup path on encrypted storage'
try {
    if (Test-Path -LiteralPath $backup) { throw 'Backup already exists' }
    pg_dump --no-password --format=custom --file=$backup
    if ($LASTEXITCODE -ne 0) { throw 'Backup failed' }
    pg_restore --list $backup | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Backup archive validation failed' }
} finally {
    Remove-Item Env:PGHOST,Env:PGPORT,Env:PGDATABASE,Env:PGUSER,Env:PGPASSWORD,Env:PGSSLMODE,Env:PGCHANNELBINDING,Env:PGSSLROOTCERT
}
```

Test restoration only in a separate disposable database or branch. Neon restore availability and retention depend on the plan.

Inspect the database, review pending migrations, then migrate with the matching JAR and run preview/apply only if a new reviewed catalog is needed. Deploy the reviewed commit manually. An application-only rollback to Render's last healthy deploy works only when its packaged migrations still validate against the database. For incompatible schema changes, prefer a forward fix or a deliberate switch to a separately restored database after checking writes since the backup. Leave the existing database available for reconciliation.

## Troubleshooting and capacity

- A startup failure about missing configuration calls for checking the Render variable names and the effective profile. If a database cannot be verified, compare the direct endpoint, database, allowed network and role with Neon. The URL requires `verify-full`, channel binding and the JVM trust store. Retry an operator command after a cold start only after checking the report and database state.
- A schema mismatch calls for `inspect` with the JAR for the intended commit. Review the history and extension permissions with the database owner. Use a new forward migration if a schema correction is necessary.
- On the free 512 MB / 0.1 CPU instance the image caps the Java heap at 176 MiB, direct buffers at 24 MiB and code cache at 32 MiB, and starts with one visible processor. The profile limits Tomcat to 16 request threads and Hikari to four connections. Check Render's memory and restart charts under representative traffic before judging capacity. Free instances can sleep and cold requests can be slower. Their filesystem is ephemeral.
- If the map provider fails, use the built-in Arabic map retry and check the browser network and security console. Static assets and their credits are packaged with the app, and the profile grants an hour of HTTP freshness to static resources. The application serves its own HTML and API over the same origin. Protect the provider policy and attribution.

Provider documentation covers the [Render web service configuration](https://render.com/docs/web-services), [free tier](https://render.com/docs/free), [health checks](https://render.com/docs/health-checks), [shell availability](https://render.com/docs/ssh), [Neon pooling and direct connections](https://github.com/neondatabase/website/blob/main/content/docs/connect/connection-pooling.md), and [pgJDBC TLS verification](https://jdbc.postgresql.org/documentation/ssl/).

## قائمة التحقق قبل النشر

- ثبّت نسخة `main` التي راجعها الفريق، وتحقق من بصمة البيانات والصور المرفقة.
- أدخل متغيّرات Render، ثم افحص Neon المصرّح به وخذ نسخة احتياطية إذا كان يحتوي على بيانات.
- نفّذ الترحيلات بالنسخة المطابقة، وافحص معاينة V3 قبل الاستيراد المعتمد، ثم تحقق من إعادة المعاينة.
- شغّل النشر اليدوي واضبط `/healthz`، واختبر HTTPS والكوكيز والصور والخريطة.
- أنشئ المسؤول الأول، وأزل أسرار إنشائه المؤقتة، واستخدم حسابات تقييم مستقلة للمساهمة والمراجعة.
