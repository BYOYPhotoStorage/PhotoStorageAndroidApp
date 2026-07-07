GRADLE := ./gradlew
ADB := adb
PACKAGE := com.hriyaan.photostorage
MAIN_ACTIVITY := $(PACKAGE)/.MainActivity

COMPANION_PACKAGE := com.photostorage.tester
COMPANION_ACTIVITY := $(COMPANION_PACKAGE)/.MainActivity
COMPANION_MODULE := companion

UV := uv
E2E_TAG ?= manual
E2E_REPORT ?= ./e2e-reports/$(E2E_TAG).json
E2E_BUCKET ?= test0307
E2E_DIR := e2e-runner
E2E_RUNNER := ./e2e-runner/run-scenario.sh

ifneq (,$(wildcard ./e2e-runner/.env))
    include ./e2e-runner/.env
    export
endif

.PHONY: help build test lint install run bundle clean reset stop logs appLogs kill maestro-test build-companion install-companion run-companion clean-companion kill-companion logs-companion e2e-baseline e2e-idempotent e2e-verify e2e-clean e2e-clean-tag e2e-clean-all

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
	@echo "  make reset   - Force-stop, clear app data, and uninstall the main app"
	@echo "  make stop    - Stop the Gradle daemon"
	@echo "  make logs    - Tail logcat filtered to this app"
	@echo "  make appLogs - Print the persisted app log file from the device"
	@echo "  make kill    - Force-stop the app on the connected device"
	@echo "  make maestro-test - Run Maestro smoke test (test0307 login)"
	@echo ""
	@echo "E2E runner - available make commands"
	@echo ""
	@echo "  make e2e-baseline       - B2_REF_PREFIX=\"\" make e2e-baseline"
	@echo "  make e2e-baseline       - Run the baseline inject + upload E2E scenario"
	@echo "  make e2e-verify         - Verify uploaded media for E2E_TAG"
	@echo "  make e2e-clean          - Delete all ps_test_ objects and device test media"
	@echo "  make e2e-clean-tag      - Delete test media objects for E2E_TAG"
	@echo "  make e2e-clean-all      - Delete every object from the upload bucket"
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

reset: ## Force-stop, clear app data, and uninstall the main app
	@echo "Resetting $(PACKAGE)..."
	$(ADB) shell am force-stop $(PACKAGE) || true
	$(ADB) shell pm clear $(PACKAGE) || true
	$(ADB) uninstall $(PACKAGE) || true
	@echo "Reset complete."

stop: ## Stop the Gradle daemon
	$(GRADLE) --stop

logs: ## Tail logcat filtered to this app (run while app is open)
	$(ADB) logcat --pid=$$($(ADB) shell pidof $(PACKAGE))

appLogs: ## Print the persisted app log file from the device
	$(ADB) shell run-as $(PACKAGE) cat files/logs/app.log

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

e2e-baseline: ## Run the baseline inject + upload E2E scenario
	$(E2E_RUNNER) $(PWD)/e2e-runner/scenarios/photo-upload-baseline.sh

e2e-idempotent: ## Run the idempotent photo lifecycle E2E scenario
	$(E2E_RUNNER) $(PWD)/e2e-runner/scenarios/idempotent-lifecycle.sh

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

e2e-verify: ## Verify uploaded media for E2E_TAG (default: manual)
	$(UV) run --with-requirements $(E2E_DIR)/requirements.txt \
		$(E2E_DIR)/verify_bucket.py \
		--tag $(E2E_TAG) \
		--report $(E2E_REPORT) \
		--bucket $(E2E_BUCKET)

e2e-clean-tag: ## Delete test media objects for E2E_TAG (default: manual)
	$(UV) run --with-requirements $(E2E_DIR)/requirements.txt \
		$(E2E_DIR)/cleanup_bucket.py \
		--tag $(E2E_TAG) \
		--yes \
		--bucket $(E2E_BUCKET)

e2e-clean-all: ## Delete every object from the upload bucket
	$(UV) run --with-requirements $(E2E_DIR)/requirements.txt \
		$(E2E_DIR)/cleanup_bucket.py \
		--empty-bucket \
		--yes \
		--bucket $(E2E_BUCKET)

e2e-clean: ## Delete all ps_test_ objects from the test bucket and device
	$(UV) run --with-requirements $(E2E_DIR)/requirements.txt \
		$(E2E_DIR)/cleanup_bucket.py \
		--all-test-media \
		--yes \
		--bucket $(E2E_BUCKET)
	$(ADB) shell am start-service \
		-a com.photostorage.tester.WIPE_ALL_TEST_MEDIA \
		-n com.photostorage.tester/.InjectionService || true
