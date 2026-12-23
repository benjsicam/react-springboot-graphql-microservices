# Root tasks for the web app, the API gateway and the microservices.
# Run `make help` to list them.

SHELL := /bin/bash
.SHELLFLAGS := -eu -o pipefail -c
.DEFAULT_GOAL := help

# The steps of `start` must run in order, even under `make -j`.
.NOTPARALLEL:

GRADLE := ./gradlew
PROTOC_GEN_DOC_IMAGE ?= pseudomuto/protoc-gen-doc

.PHONY: help
help: ## List the available targets
	@grep -E '^[a-zA-Z_-]+:.*?## ' $(MAKEFILE_LIST) | \
		awk 'BEGIN {FS = ":.*?## "}; {printf "  \033[36m%-16s\033[0m %s\n", $$1, $$2}'

.PHONY: install
install: ## Install the web app's npm dependencies (Gradle fetches the Java ones itself)
	cd web-app && npm ci

.PHONY: lint
lint: ## Compile every Java module with all lint warnings, and lint the web app, fixing what ESLint can fix
	$(GRADLE) compileJava compileTestJava
	cd web-app && npm run lint:fix

.PHONY: build
build: ## Compile the gateway and the microservices into their jars, and build the web app
	$(GRADLE) assemble
	cd web-app && npm run build

.PHONY: test
test: ## Run every test: the Java modules' (Docker is needed for Testcontainers) and the web app's
	$(GRADLE) build
	cd web-app && npm test

.PHONY: schema
schema: ## Regenerate the web app's GraphQL types from the gateway's schema (api-gateway/src/main/resources/graphql)
	cd web-app && npm run codegen

.PHONY: web-dev
web-dev: ## Run the web app's dev server on http://localhost:5173, with /graphql forwarded to the gateway on :3000
	cd web-app && npm run dev

.PHONY: docker-build
docker-build: ## Build the Docker images
	docker compose build

.PHONY: docker-start
docker-start: ## Start all containers with Docker Compose (the web app on http://localhost:8080)
	docker compose up

.PHONY: docker-teardown
docker-teardown: ## Stop and remove the containers
	docker compose down

.PHONY: start
start: install lint build docker-build docker-start ## Install, lint, build, then run everything in Docker

.PHONY: proto-docs
proto-docs: ## Generate docs/proto/docs.md from the .proto files
	docker run --rm \
		-v "$(CURDIR)/docs/proto:/out" \
		-v "$(CURDIR)/libs/proto/src/main/proto:/protos" \
		$(PROTOC_GEN_DOC_IMAGE) --doc_opt=markdown,docs.md

.PHONY: jwt-secret
jwt-secret: ## Print a random secret for the JWT_*_SECRET variables
	@openssl rand -base64 32
