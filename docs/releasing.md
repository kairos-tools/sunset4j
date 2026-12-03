# Releasing

For maintainers. Three modules go to Maven Central under `io.github.kairos-tools`: `sunset4j-core`,
`sunset4j-spring-boot-starter` and `sunset4j-client`. The samples and integration tests are never published.

**A published version is permanent.** It cannot be changed or deleted. If a release candidate is broken, publish the
next one.

## Versions

| Version | Used for |
| --- | --- |
| `0.3.0-SNAPSHOT` | Development. In `gradle.properties`, never published |
| `0.3.0-RC1` | Release candidate |
| `0.3.0` | Release |

The release workflow passes its version to the build, so `gradle.properties` stays as it is during a release.

## One-time setup

1. **Namespace.** `io.github.kairos-tools` must be verified in the [Central Portal](https://central.sonatype.com). It
   already is.
2. **Portal token.** In the portal, generate a user token. It consists of a user name and a password.
3. **Signing key.** Use the key that signs the other `kairos-tools` libraries, or create one:

   ```bash
   gpg --quick-gen-key "Sunset4j release <you@example.com>" ed25519 sign 2y
   ```

   Publish its public half, because Maven Central checks signatures against public key servers. The name and email
   address in the key become public too.

   ```bash
   gpg --keyserver keyserver.ubuntu.com --send-keys <KEY_ID>
   ```

4. **Repository secrets.** With these commands, the values stay out of your shell history:

   ```bash
   gh secret set MAVEN_CENTRAL_USERNAME --repo kairos-tools/sunset4j
   ```

   ```bash
   gh secret set MAVEN_CENTRAL_PASSWORD --repo kairos-tools/sunset4j
   ```

   ```bash
   gpg --armor --export-secret-keys <KEY_ID> | gh secret set SIGNING_KEY --repo kairos-tools/sunset4j
   ```

   ```bash
   gh secret set SIGNING_KEY_PASSWORD --repo kairos-tools/sunset4j
   ```

## Making a release

1. **Prepare `main`** with a pull request:
   - Set the new version in `README.md` and `docs/client.md`.
   - For a final release, replace "unreleased" in `CHANGELOG.md` with the date, and update the status note in
     `README.md`.
2. **Run the Release workflow** on `main` from the Actions tab, with the version, such as `0.3.0-RC1`. It checks the
   version and the secrets, builds and tests, then signs and uploads. If the upload worked, it creates the tag
   `v0.3.0-RC1` and a draft GitHub release.
3. **Publish in the portal.** Open [Deployments](https://central.sonatype.com/publishing/deployments), check that all
   three modules are listed and valid, and press **Publish**. Until then, you can still drop the deployment. It can take
   a while until the files are on Maven Central.
4. **Try it** in a new project that uses only `mavenCentral()`.
5. **Publish the draft GitHub release.**
6. **After a final release,** set the next version in `gradle.properties`, such as `0.4.0-SNAPSHOT`.

**If something goes wrong:**

- **The workflow failed before the upload:** nothing was published or tagged. Run it again.
- **It failed after the upload:** drop the deployment in the portal, delete the tag `v0.3.0-RC1` and the draft release
  if they exist, and run it again.
- **You dropped a deployment:** delete its tag and draft release before you use the same version again.

## Checking the files without publishing

```bash
./gradlew publishToMavenLocal -Pversion=0.3.0-RC1
```

This puts the same files into `~/.m2/repository/io/github/kairos-tools`, unsigned. Delete them afterwards, so that your
other projects do not use them by accident.
