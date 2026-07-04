GRADLE := ./gradlew
ADB := adb
PACKAGE := com.hriyaan.photostorage
MAIN_ACTIVITY := $(PACKAGE)/.MainActivity

.PHONY: help build test lint install run bundle clean stop logs kill maestro-test

help: ## Show available commands
	@echo "PhotoStorage - available make commands"
	@echo ""
	@echo "  make build   - Compile the debug app"
	@echo "  make test    - Run unit tests"
	@echo "  make lint    - Run lint checks"
	@echo "  make install - Build and install debug APK on connected device"
	@echo "  make run     - Install and launch the app on connected device"
	@echo "  make bundle  - Build release app bundle (AAB)"
	@echo "  make clean   - Delete build outputs"
	@echo "  make stop    - Stop the Gradle daemon"
	@echo "  make logs    - Tail logcat filtered to this app"
	@echo "  make kill    - Force-stop the app on the connected device"
	@echo "  make maestro-test - Run Maestro smoke test (test0307 login)"

MAESTRO := $(HOME)/.maestro/bin/maestro
MAESTRO_JAVA_HOME := $(HOME)/.jdks/jdk-17.0.19+10/Contents/Home
MAESTRO_FLOW := maestroTests/login-with-test0307.yaml

build: ## Compile the debug app
	$(GRADLE) build --console=plain --quiet

test: ## Run unit tests
	$(GRADLE) test --console=plain --quiet

lint: ## Run lint checks
	$(GRADLE) lint --console=plain --quiet

install: ## Build and install debug APK on connected device
	$(GRADLE) installDebug --console=plain --quiet

run: install ## Install and launch the app on connected device
	$(ADB) shell am start -n $(MAIN_ACTIVITY)

bundle: ## Build release app bundle (AAB)
	$(GRADLE) bundleRelease --console=plain --quiet

clean: ## Delete build outputs
	$(GRADLE) clean --console=plain --quiet

stop: ## Stop the Gradle daemon
	$(GRADLE) --stop

logs: ## Tail logcat filtered to this app (run while app is open)
	$(ADB) logcat --pid=$$($(ADB) shell pidof $(PACKAGE))

kill: ## Force-stop the app on the connected device
	$(ADB) shell am force-stop $(PACKAGE)

maestro-test: ## Run Maestro smoke test (login with test0307 bucket)
	@if [ ! -d "$(MAESTRO_JAVA_HOME)" ]; then \
		echo "Java 17+ not found at $(MAESTRO_JAVA_HOME)."; \
		echo "Download Temurin JDK 17 or set JAVA_HOME to a Java 17+ install."; \
		exit 1; \
	fi
	@if [ ! -f "$(MAESTRO)" ]; then \
		echo "Maestro not found. Install with:"; \
		echo "  curl -fsSL \"https://get.maestro.mobile.dev\" | bash"; \
		exit 1; \
	fi
	$(ADB) shell pm clear $(PACKAGE)
	$(ADB) shell pm grant $(PACKAGE) android.permission.READ_MEDIA_IMAGES || true
	$(ADB) shell pm grant $(PACKAGE) android.permission.READ_MEDIA_VIDEO || true
	$(ADB) shell pm grant $(PACKAGE) android.permission.POST_NOTIFICATIONS || true
	JAVA_HOME="$(MAESTRO_JAVA_HOME)" PATH="$(HOME)/.maestro/bin:$(PATH)" $(MAESTRO) test $(MAESTRO_FLOW)
