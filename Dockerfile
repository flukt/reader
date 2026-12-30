# syntax=docker/dockerfile:1

# Репродуцируемое окружение сборки проекта reader:
# JDK 17 + Go + Android SDK/NDK. Используется для локальной сборки, CI и прогона тестов.

# Go 1.26+: golang.org/x/mobile (gomobile/gobind) требует go >= 1.26.0.
ARG GO_VERSION=1.26.12
# Пин gomobile под версию x/mobile из catalog-go/go.mod (воспроизводимость).
ARG GOMOBILE_VERSION=v0.0.0-20261210021432-8278c22f72ca
ARG JDK_IMAGE=eclipse-temurin:17-jdk-noble
ARG ANDROID_PLATFORM=android-35
ARG ANDROID_BUILD_TOOLS=35.0.0
ARG NDK_VERSION=27.0.12077973
ARG CMDLINE_TOOLS_BUILD=11076708

# ---------- 1. Тулчейн: JDK + Go + Android SDK/NDK ----------
FROM ${JDK_IMAGE} AS toolchain
ARG GO_VERSION
ARG ANDROID_PLATFORM
ARG ANDROID_BUILD_TOOLS
ARG NDK_VERSION
ARG CMDLINE_TOOLS_BUILD

ENV DEBIAN_FRONTEND=noninteractive
# gcc + libc6-dev нужны хостовому `go test -race` (race-детектор требует cgo и C-компилятор);
# с появлением gcc Go включает cgo по умолчанию, поэтому заголовки glibc обязательны.
# ccache — кэш объектных файлов нативной сборки llama.cpp (см. READER_NATIVE_CCACHE ниже).
RUN apt-get update && apt-get install -y --no-install-recommends \
        wget unzip git curl ca-certificates cmake ninja-build pkg-config gcc libc6-dev ccache \
    && rm -rf /var/lib/apt/lists/*

# Включаем ccache для нативной сборки (CMakeLists читает эту переменную).
ENV READER_NATIVE_CCACHE=1

# Go
RUN wget -q "https://go.dev/dl/go${GO_VERSION}.linux-amd64.tar.gz" -O /tmp/go.tgz \
 && tar -C /usr/local -xzf /tmp/go.tgz \
 && rm /tmp/go.tgz
ENV PATH="/usr/local/go/bin:${PATH}"

# Android SDK (cmdline-tools + platform + build-tools + NDK для JNI-модулей)
ENV ANDROID_HOME=/opt/android-sdk
RUN mkdir -p "${ANDROID_HOME}/cmdline-tools" \
 && wget -q "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_BUILD}_latest.zip" -O /tmp/cmdline.zip \
 && unzip -q /tmp/cmdline.zip -d /tmp/cmdline \
 && mv /tmp/cmdline/cmdline-tools "${ANDROID_HOME}/cmdline-tools/latest" \
 && rm -rf /tmp/cmdline /tmp/cmdline.zip
ENV PATH="${ANDROID_HOME}/cmdline-tools/latest/bin:${ANDROID_HOME}/platform-tools:${PATH}"

RUN yes | sdkmanager --licenses >/dev/null 2>&1 || true \
 && sdkmanager "platform-tools" "platforms;${ANDROID_PLATFORM}" \
        "build-tools;${ANDROID_BUILD_TOOLS}" "ndk;${NDK_VERSION}" "cmake;3.22.1"

# ---------- 2. Зависимости (кэшируемый слой) ----------
FROM toolchain AS deps
WORKDIR /src

COPY gradle ./gradle
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY catalog-go/go.mod catalog-go/go.sum ./catalog-go/

RUN chmod +x gradlew \
 && ./gradlew --no-daemon -q help \
 && cd catalog-go && go mod download

# Шрифты «из коробки» (OFL) — до основной сборки, чтобы res/font был заполнен.
COPY scripts ./scripts
RUN ./scripts/fetch-fonts.sh || echo "WARNING: не все шрифты скачались — проверьте scripts/fetch-fonts.sh"

# ---------- 3. Сборка APK ----------
FROM deps AS build

# gomobile для сборки AAR каталогов (catalog-go); бинарь go install кладёт в ~/go/bin.
# init обязателен (создаёт $GOPATH/pkg/gomobile), но внутри ставит gobind@latest —
# поэтому после него переустанавливаем запиненный gobind.
# Слой намеренно до COPY . . — не зависит от исходников и кэшируется между сборками.
ENV PATH="/root/go/bin:${PATH}"
ARG GOMOBILE_VERSION
RUN go install "golang.org/x/mobile/cmd/gomobile@${GOMOBILE_VERSION}" \
 && gomobile init \
 && go install "golang.org/x/mobile/cmd/gobind@${GOMOBILE_VERSION}"

COPY . .

# Кэш FetchContent: тарболл llama.cpp не перекачивается при каждой пересборке.
ENV READER_FETCHCONTENT_DIR=/tmp/reader-fetchcontent
# cache-mount: кэш ccache (объекты llama.cpp) и исходники FetchContent переживают пересборки.
RUN --mount=type=cache,target=/root/.ccache \
    --mount=type=cache,target=/tmp/reader-fetchcontent \
    ./gradlew --no-daemon assembleDebug

# ---------- 4. Тесты: Kotlin unit-тесты + Go-тесты, гейт покрытия Kover ----------
# `test` покрывает и Android-модули (unit-тесты всех вариантов), и чистые JVM-модули.
# --continue: прогонять все тесты даже при падениях — все ошибки за один итерацию.
FROM build AS test
RUN --mount=type=cache,target=/root/.ccache \
    --mount=type=cache,target=/tmp/reader-fetchcontent \
    ./gradlew --no-daemon --continue test koverVerify \
 && cd catalog-go && go vet ./... && go test -race -coverprofile=coverage.out ./...

# ---------- 5. Артефакты ----------
FROM toolchain AS artifacts
WORKDIR /src
COPY --from=build /src/app/build/outputs/apk/ /apk/