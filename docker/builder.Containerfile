# Wrappli build environment.
# Not Alpine: Android SDK build tools (aapt2, d8 natives) are glibc binaries and do not run on musl.
FROM docker.io/library/eclipse-temurin:21-jdk-noble

ARG CMDLINE_TOOLS=commandlinetools-linux-16111833_latest.zip
ENV ANDROID_HOME=/opt/android-sdk \
    ANDROID_SDK_ROOT=/opt/android-sdk \
    GRADLE_USER_HOME=/gradle \
    ANDROID_USER_HOME=/gradle/android

RUN apt-get update \
 && apt-get install -y --no-install-recommends unzip curl \
 && rm -rf /var/lib/apt/lists/* \
 && mkdir -p $ANDROID_HOME/cmdline-tools \
 && curl -fsSL -o /tmp/ct.zip https://dl.google.com/android/repository/$CMDLINE_TOOLS \
 && unzip -q /tmp/ct.zip -d $ANDROID_HOME/cmdline-tools \
 && mv $ANDROID_HOME/cmdline-tools/cmdline-tools $ANDROID_HOME/cmdline-tools/latest \
 && rm /tmp/ct.zip \
 && yes | $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses > /dev/null \
 && $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --install \
      "platform-tools" "platforms;android-37.1" "build-tools;36.0.0" > /dev/null

WORKDIR /app
