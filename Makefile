# Build, install and test the callgraph Maven plugin.
#   make help
# Maven flags (proxy, -o, -s) go into MVN_OPTS:  make install MVN_OPTS="-o"
# The integration tests run Maven inside a container; IT_MAVEN_ARGS goes to that Maven: IT_MAVEN_ARGS=-o

MVN ?= mvn
MVN_OPTS ?=
SETTINGS ?= $(HOME)/.m2/settings.xml
IT_MAVEN_ARGS ?=

IT_OPTS = -Dit.mavenArgs=$(IT_MAVEN_ARGS)
# Only the integration tests: they live in their own module.
ONLY_ITS = -pl it

VERSION := $(shell sed -n 's:^  <version>\(.*\)</version>$$:\1:p' pom.xml | head -1)

.PHONY: help build test verify install register enable-prefix uninstall cli it it-cache-clean it-dynamic \
        it-static it-maven17 clean

help: ## list the targets
	@grep -E '^[a-z0-9-]+:.*## ' $(MAKEFILE_LIST) | sed 's/:.*## /\t/' | column -t -s "$$(printf '\t')"

build: ## compile, run the unit tests, package (no integration tests)
	$(MVN) $(MVN_OPTS) package -DskipITs

test: ## unit tests only
	$(MVN) $(MVN_OPTS) test

verify: ## unit tests and integration tests (Testcontainers, needs Docker); the usual mvn verify
	$(MVN) $(MVN_OPTS) verify $(IT_OPTS)

install: ## install the plugin into the local Maven repository (~/.m2) without the integration tests
	$(MVN) $(MVN_OPTS) install -DskipITs

register: install ## install, then say how to use the short callgraph: prefix
	@echo
	@echo "Installed local.callgraph:callgraph-maven-plugin:$(VERSION)."
	@echo "Full name:   mvn local.callgraph:callgraph-maven-plugin:$(VERSION):static"
	@echo "Short name:  run 'make enable-prefix' once, then: mvn callgraph:static"

enable-prefix: ## add local.callgraph to pluginGroups in ~/.m2/settings.xml (keeps a backup)
	@test -f $(SETTINGS) || { echo "$(SETTINGS) does not exist; create it with a pluginGroups entry for local.callgraph"; exit 1; }
	@if grep -q 'local.callgraph' $(SETTINGS); then echo "already registered in $(SETTINGS)"; exit 0; fi; \
	cp $(SETTINGS) $(SETTINGS).callgraph.bak; \
	if grep -q '<pluginGroups>' $(SETTINGS); then \
	  sed -i 's|<pluginGroups>|<pluginGroups>\n    <pluginGroup>local.callgraph</pluginGroup>|' $(SETTINGS); \
	else \
	  sed -i 's|</settings>|  <pluginGroups>\n    <pluginGroup>local.callgraph</pluginGroup>\n  </pluginGroups>\n</settings>|' $(SETTINGS); \
	fi; \
	echo "registered; backup in $(SETTINGS).callgraph.bak"

uninstall: ## remove the plugin from the local Maven repository
	$(MVN) $(MVN_OPTS) dependency:purge-local-repository -DmanualInclude=local.callgraph:callgraph-maven-plugin,local.callgraph:callgraph-core,local.callgraph:callgraph-collector,local.callgraph:callgraph-parent -DreResolve=false

cli: ## build cli/target/callgraph-cli-VERSION.jar, a runnable jar for fast queries
	$(MVN) $(MVN_OPTS) package -pl cli -am -DskipTests -DskipITs
	@echo "java -jar $(CURDIR)/cli/target/callgraph-cli-$(VERSION).jar"

# Integration tests (Testcontainers): a container builds the plugin from the current sources and runs Maven on
# sample projects; its Maven repository is the Docker volume callgraph-it-m2, not ~/.m2.
# The first run builds the test image (pulls eclipse-temurin 11 and 17 and maven 3.9 on Java 21).
it: ## all integration tests, without the unit tests
	$(MVN) $(MVN_OPTS) verify $(ONLY_ITS) $(IT_OPTS)

it-dynamic: ## integration tests: the dynamic goal (test JVMs 11, 17, 21, dry run, includes) and its query
	$(MVN) $(MVN_OPTS) verify $(ONLY_ITS) $(IT_OPTS) -Dit.test=DynamicRecordingIT

it-static: ## integration tests: the static goal (modes, stacks, dry run, dependencies) and its query
	$(MVN) $(MVN_OPTS) verify $(ONLY_ITS) $(IT_OPTS) -Dit.test=StaticAnalysisIT

it-maven17: ## integration tests: Maven on Java 17 cannot load the plugin
	$(MVN) $(MVN_OPTS) verify $(ONLY_ITS) $(IT_OPTS) -Dit.test=MavenOnOlderJavaIT

clean: ## remove target/
	$(MVN) $(MVN_OPTS) clean

it-cache-clean: ## remove the Docker volume that holds the Maven repository of the integration tests
	docker volume rm callgraph-it-m2
