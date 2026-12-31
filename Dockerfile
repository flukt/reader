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
# bzip2 — распаковка .tar.bz2 в scripts/fetch-sherpa.sh (нативные .so + модель TTS).
RUN apt-get update && apt-get install -y --no-install-recommends \
        wget unzip git curl ca-certificates cmake ninja-build pkg-config gcc libc6-dev ccache bzip2 \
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

# Прогрев кэша графа модулей для офлайн-сборки AAR каталогов (см. GOPROXY=off
# в стадии build): gomobile bind внутри запускает `go list -m all` и `go mod tidy`
# во временном каталоге с плоским списком require — `go mod download` не тянет
# транзитивные .mod-файлы (goldmark, go-cmp и прочие от x/tools/x/mobile), и без
# них офлайн-сборка падает с «module lookup disabled»; gomobile при этом глотает
# ошибку `go list -m all` и пишет пустой go.mod — снаружи виден невнятный
# «missing module declaration». Прогрев: списки модулей для всех четырёх
# архитектур + scratch-модуль с ними как require (его обход графа добирает
# транзитивные .mod и состояние sumdb). Нужны только go.mod/go.sum — исходники
# каталога для обхода графа не требуются.
RUN <<'EOF'
set -eu
chmod +x gradlew
./gradlew --no-daemon -q help
cd catalog-go
go mod download
PROXY="https://proxy.golang.org,direct"
GOVER=$(awk '/^go /{print $2}' go.mod)
: > /tmp/modlist.txt
for arch in arm arm64 amd64 386; do
    GOOS=android GOARCH=$arch GOPROXY="$PROXY" go list -m all >> /tmp/modlist.txt
done
mkdir -p /tmp/warmmod
cd /tmp/warmmod
{
    echo "module warm"
    echo
    echo "go $GOVER"
    echo
    echo "require ("
    awk 'NF>=2 {print "\t" $1, $2}' /tmp/modlist.txt | sort -u
    echo ")"
} > go.mod
GOPROXY="$PROXY" GOFLAGS=-mod=mod go list -m all > /dev/null
cd /
rm -rf /tmp/warmmod /tmp/modlist.txt
EOF

# Шрифты «из коробки» (OFL) — до основной сборки, чтобы res/font был заполнен.
COPY scripts ./scripts
RUN ./scripts/fetch-fonts.sh || echo "WARNING: не все шрифты скачались — проверьте scripts/fetch-fonts.sh"

# ---------- 3. gomobile для AAR каталогов ----------
# gomobile для сборки AAR каталогов (catalog-go); бинарь go install кладёт в ~/go/bin.
# init обязателен (создаёт $GOPATH/pkg/gomobile), но внутри ставит gobind@latest —
# поэтому после него переустанавливаем запиненный gobind.
# Отдельная стадия: CI (target: gomobile) использует образ с тулчейном и gomobile
# без тяжёлого assembleDebug — слои кэшируются между коммитами (здесь нет COPY . .).
FROM deps AS gomobile
ENV PATH="/root/go/bin:${PATH}"
ARG GOMOBILE_VERSION
RUN go install "golang.org/x/mobile/cmd/gomobile@${GOMOBILE_VERSION}" \
 && gomobile init \
 && go install "golang.org/x/mobile/cmd/gobind@${GOMOBILE_VERSION}"

# ---------- 4. Сборка APK ----------
FROM gomobile AS build

COPY . .

# Go-модули полностью закэшированы в образе (стадия deps: go mod download;
# build: go install gomobile/gobind тянет x/tools и прочее). Сеть до
# proxy.golang.org/sum.golang.org из сборок нестабильна (TLS-таймауты), а
# gomobile bind внутри запускает go list и go mod tidy — при недоступном
# прокси сборка AAR каталогов падает с невнятной ошибкой («missing module
# declaration» от gomobile, который глотает ошибку go list). GOPROXY=off:
# весь Go-код в образе работает строго по локальному кэшу, хэши сверяются
# по go.sum. Новый Go-зависимый добавляем через go.mod/go.sum — слой deps
# пересоберётся с сетью и закэширует модуль.
ENV GOPROXY=off

# Кэш FetchContent: тарболл llama.cpp не перекачивается при каждой пересборке.
ENV READER_FETCHCONTENT_DIR=/tmp/reader-fetchcontent
# cache-mount: кэш ccache (объекты llama.cpp) и исходники FetchContent переживают пересборки.
# gomobileBind подтягивается dependsOn у всех KotlinCompile — отдельный вызов не нужен.
RUN --mount=type=cache,target=/root/.ccache \
    --mount=type=cache,target=/tmp/reader-fetchcontent \
    ./gradlew --no-daemon assembleDebug

# ---------- 5. Тесты: Kotlin unit-тесты + Go-тесты, гейт покрытия Kover ----------
# `test` покрывает и Android-модули (юнит-тесты debug-варианта; у UI-фичей release-
# юнит-тесты отключены — манифест с ComponentActivity для Robolectric только в debug),
# и чистые JVM-модули.
# --continue: прогонять все тесты даже при падениях — все ошибки за один итерацию.
FROM build AS test
# Кэш /root/.m2: Robolectric при первом прогоне скачивает android-all jar (SDK 35,
# ~150 МБ) в локальный maven-репозиторий; cache-mount переживает пересборки.
RUN --mount=type=cache,target=/root/.ccache \
    --mount=type=cache,target=/tmp/reader-fetchcontent \
    --mount=type=cache,target=/root/.m2 \
    ./gradlew --no-daemon --continue test koverVerify \
 && cd catalog-go && go vet ./... && go test -race -coverprofile=coverage.out ./...

# ---------- 6. Артефакты ----------
FROM toolchain AS artifacts
WORKDIR /src
COPY --from=build /src/app/build/outputs/apk/ /apk/