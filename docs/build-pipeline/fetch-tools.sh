#!/bin/sh
# Print (never auto-run) the commands to fetch the no-Gradle toolchain.
# The pipeline itself never downloads tools or secrets; you review and run.
set -eu
cat <<'EOF'
No-Gradle Android toolchain — fetch guide (review, then run yourself)
=====================================================================

1) JDK 17 (javac)
   Debian/Ubuntu:  sudo apt install openjdk-17-jdk
   Manual:         export JAVA_HOME=/path/to/jdk17   (java 17.0.x)

2) Android SDK platform + build-tools (aapt2, d8.jar, zipalign, apksigner)
   Install Android Studio OR command-line tools from developer.android.com,
   then:
     sdkmanager "platforms;android-35" "build-tools;36.0.0"
   Point ANDROID_HOME at the SDK root. Overrides if needed:
     AAPT2=$ANDROID_HOME/build-tools/36.0.0/aapt2
     R8JAR=$ANDROID_HOME/build-tools/36.0.0/lib/d8.jar
     ANDROID_JAR=$ANDROID_HOME/platforms/android-35/android.jar

3) Optional project libs are vendored in-repo (LatchKey: libs/core-*.jar ZXing;
   Sojourner: libs/*.jar archives). No network fetch at build time.

4) Debug signing key (NEVER commit; create your own):
     keytool -genkeypair -keystore debug.keystore -alias debug \
       -keyalg RSA -keysize 2048 -validity 10950 \
       -dname "CN=Example, O=Example, C=US" -storepass <choose-one>
   Reference it from build.json signing.keystore (env: KEYSTORE override
   in your wrapper script if you prefer).

5) BionicShell-style extras (only if your app needs them):
   - ECJ compiler: set ECJ_JAR=/path/to/ecj-3.40.0.jar (ECJ instead of javac)
   - Native: aarch64-linux-gnu-gcc + musl-gcc + Android NDK (build_native.py)
   - llama.cpp payload: python3 scripts/fetch_llama.py --variant generic

Verify before building:
  java -version; "$AAPT2" version; ls "$ANDROID_JAR" "$R8JAR"
EOF
