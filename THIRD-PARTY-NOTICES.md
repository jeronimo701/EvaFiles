# Third-party licenses and notices

Ubuntu and Ubuntu Mono font license and copyright notices are preserved verbatim in `app/src/main/assets/licenses/`.

AndroidX / Jetpack Compose and the Gradle Wrapper are distributed by their upstream projects under Apache-2.0; Kotlin uses Apache-2.0. The included Gradle Wrapper JAR retains its embedded notices.

Runtime library dependencies are resolved by Gradle; the source archive does not vendor their binaries. Texts found in the distributed upstream artifacts are copied verbatim under `licenses/third-party/`. For artifacts without embedded copies see the upstream sites and pinned dependencies below.

- `com.hierynomus:smbj:0.15.0` — Apache-2.0; https://github.com/hierynomus/smbj
- `com.rapid7.client:dcerpc:0.12.13` — BSD-3-Clause; https://github.com/rapid7/smbj-rpc/tree/dcerpc-0.12.13
- `com.github.mwiede:jsch:2.28.9` — BSD-3-Clause and ISC (embedded jBCrypt); https://github.com/mwiede/jsch
- `commons-net:commons-net:3.13.0` — Apache-2.0; https://commons.apache.org/proper/commons-net/
- `com.hierynomus:asn-one:0.6.0` — Apache-2.0; https://github.com/hierynomus/asn-one
- `org.slf4j:slf4j-api:2.0.18` — MIT; https://www.slf4j.org/license.html
- `net.engio:mbassador:1.3.2` — MIT; https://github.com/bennidi/mbassador
- `org.bouncycastle:bcprov-jdk18on:1.85.2` — Bouncy Castle license; https://www.bouncycastle.org/licence.html

Gradle also resolves transitive libraries; their POMs specify their upstream terms. JUnit 4 (EPL 1.0) is test-only.
Apache-2.0 text is included with the upstream Commons Net notices. The project itself is not assigned any new license by this document.

## Telegram native components

The packaged TDLib and OpenSSL-related native libraries retain their upstream license notices in `licenses/TDLib-LICENSE_1_0.txt` and `licenses/OpenSSL-LICENSE.txt` (or corresponding paths within the source tree). TDLib: https://github.com/tdlib/td ; OpenSSL: https://www.openssl.org/ .
