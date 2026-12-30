.PHONY: build test go-test docker-build docker-test clean

## Локальная сборка debug-APK (нужны JDK 17, Android SDK, Go + gomobile)
build:
	./gradlew assembleDebug

## Локальные тесты: Kotlin unit-тесты + Go-тесты каталогов
test:
	./gradlew testDebugUnitTest
	cd catalog-go && go test ./...

## Только Go-тесты (с гонкой и покрытием)
go-test:
	cd catalog-go && go test -race -coverprofile=coverage.out ./...

## Сборка APK в Docker (репроducible-окружение: JDK + Go + Android SDK/NDK)
docker-build:
	docker build --target build -t reader/build .

## Полный прогон тестов в Docker с гейтом покрытия Kover
docker-test:
	docker build --target test -t reader/test .

clean:
	./gradlew clean