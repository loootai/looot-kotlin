# Publishing to Maven Central

The package is `ai.looot:looot-kotlin`. Nothing is published yet. These are the steps Walid does
once, then the steps for every release.

`ai.looot` is the same Central namespace the Java SDK (`ai.looot:looot`) uses. One namespace
verification covers every artifact under it, so if the Java SDK is already set up, skip steps 1 to
3. Reuse the token and key from steps 4 and 5 if you still have them (GitHub cannot show a stored
secret again), then add the secrets in step 6 to this repo.

Maven Central has no OIDC trusted publishing. The release workflow uses a Central Portal user
token and a GPG key stored as GitHub secrets, in a `maven-central` environment. It publishes
with the `com.vanniktech.maven.publish` Gradle plugin.

## One time

1. Sign in at https://central.sonatype.com with the looot GitHub or Google account.
2. Namespaces, Add namespace, enter `ai.looot`. The portal shows a verification key.
3. In Cloudflare DNS for `looot.ai`, add a TXT record on `@` with that key as the value. Keep it
   DNS only. Click Verify in the portal. It turns Verified within minutes.
4. Account, Generate user token. Copy the username and password it shows once.
5. Make a signing key on your machine:

   ```sh
   gpg --quick-gen-key "looot releases <your release email>" ed25519 sign 2y
   gpg --list-secret-keys --keyid-format long        # note the key id
   gpg --keyserver keys.openpgp.org --send-keys <KEY_ID>
   gpg --armor --export-secret-keys <KEY_ID>          # paste into GPG_PRIVATE_KEY
   ```

   keys.openpgp.org emails a link to confirm the address. Click it, or Central cannot find the
   key.
6. GitHub, loootai/looot-kotlin, Settings, Environments, New environment `maven-central`. Limit it
   to tags `v*` and add yourself as a required reviewer. Add these environment secrets:

   | Secret | Value |
   | --- | --- |
   | `CENTRAL_TOKEN_USERNAME` | user token username from step 4 |
   | `CENTRAL_TOKEN_PASSWORD` | user token password from step 4 |
   | `GPG_PRIVATE_KEY` | the armored private key from step 5 |
   | `GPG_PASSPHRASE` | its passphrase |

## Every release

1. Set the same version in `build.gradle.kts` (`version = "..."`) and `src/main/kotlin/ai/looot/Looot.kt`
   (`VERSION`). Move the notes in `CHANGELOG.md` under the new version.
2. Commit, then tag and push:

   ```sh
   git tag v0.1.0
   git push origin v0.1.0
   ```

3. Approve the `maven-central` deployment in the Actions tab. The workflow checks that the tag,
   `build.gradle.kts` and `VERSION` agree, runs the tests, signs, and uploads without releasing
   automatically.
4. On https://central.sonatype.com, Deployments, check the `ai.looot:looot-kotlin` deployment is
   Validated, then click Publish. It shows on
   https://central.sonatype.com/artifact/ai.looot/looot-kotlin after a short delay.
5. After the first release, remove the "not on Maven Central yet" note from `README.md`.

To check a build locally without uploading (needs JDK 17 or newer):

```sh
./gradlew build publishToMavenLocal
```
