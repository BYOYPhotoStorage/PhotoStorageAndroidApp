GRADLE := ./gradlew
ADB := adb
PACKAGE := com.hriyaan.photostorage
MAIN_ACTIVITY := $(PACKAGE)/.MainActivity

COMPANION_PACKAGE := com.photostorage.tester
COMPANION_ACTIVITY := $(COMPANION_PACKAGE)/.MainActivity
COMPANION_MODULE := companion

.PHONY: help build test lint install run bundle clean stop logs kill maestro-test build-companion install-companion run-companion clean-companion kill-companion logs-companion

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
	@echo ""
	@echo "Companion app - available make commands"
	@echo ""
	@echo "  make build-companion   - Compile the companion debug app"
	@echo "  make install-companion - Build and install companion debug APK"
	@echo "  make run-companion     - Install and launch the companion app"
	@echo "  make kill-companion    - Force-stop the companion app"
	@echo "  make logs-companion    - Tail logcat filtered to the companion app"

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

build-companion: ## Compile the companion debug app
	$(GRADLE) :$(COMPANION_MODULE):build --console=plain --quiet

install-companion: ## Build and install companion debug APK on connected device
	$(GRADLE) :$(COMPANION_MODULE):installDebug --console=plain --quiet

run-companion: install-companion ## Install and launch the companion app on connected device
	$(ADB) shell am start -n $(COMPANION_ACTIVITY)

kill-companion: ## Force-stop the companion app on the connected device
	$(ADB) shell am force-stop $(COMPANION_PACKAGE)

logs-companion: ## Tail logcat filtered to the companion app (run while app is open)
	$(ADB) logcat --pid=$$($(ADB) shell pidof $(COMPANION_PACKAGE))
