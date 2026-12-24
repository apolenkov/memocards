# =============================================================================
# VARIABLES & CONFIGURATION
# =============================================================================
GRADLE := ./gradlew
DOCKER_COMPOSE := docker compose -f docker-compose.yml -f docker-compose.dev.yml
APP_PORT := 8080

# =============================================================================
# PHONY TARGETS
# =============================================================================
.PHONY: help start stop restart logs erase clean test lint-docs check verify dev demo demo-stop status \
        docker docker-stop docker-logs docker-status infra-up infra-down infra-logs \
        infra-status stack-up stack-down stack-status jib jib-push docker-images docker-clean

# =============================================================================
# HELP
# =============================================================================
help: ## Show help
	@echo "Available commands:"
	@echo ""
	@grep -E '^[a-zA-Z_-]+:.*?## .*$$' $(MAKEFILE_LIST) | sort | awk 'BEGIN {FS = ":.*?## "}; {printf "\033[36m%-25s\033[0m %s\n", $$1, $$2}'

# =============================================================================
# INFRASTRUCTURE - Database Management
# =============================================================================
start: ## Start PostgreSQL database (with dev profile and port mapping)
	@if [ -f .env ]; then \
		set -a && . ./.env && set +a; \
	fi; \
	$(DOCKER_COMPOSE) --profile dev up -d postgres
	@echo "PostgreSQL started. Waiting for readiness..."
	@if [ -f .env ]; then \
		set -a && . ./.env && set +a; \
		until $(DOCKER_COMPOSE) --profile dev exec -T postgres pg_isready -U $$DB_USER -d $$DB_NAME; do sleep 1; done; \
	else \
		until $(DOCKER_COMPOSE) --profile dev exec -T postgres pg_isready -U memocards_user -d memocards; do sleep 1; done; \
	fi
	@echo "PostgreSQL is ready!"

stop: ## Stop PostgreSQL database
	$(DOCKER_COMPOSE) --profile dev stop postgres

restart: stop start ## Restart PostgreSQL database

logs: ## Show PostgreSQL logs
	$(DOCKER_COMPOSE) --profile dev logs -f postgres

erase: ## Remove all PostgreSQL data
	$(DOCKER_COMPOSE) --profile dev down -v
	@echo "All PostgreSQL data removed"

# =============================================================================
# CLEANUP UTILITIES
# =============================================================================
clean: ## Remove the build output and local logs
	@rm -rf logs
	$(GRADLE) clean

# =============================================================================
# TESTING
# =============================================================================
test: ## Run unit tests
	$(GRADLE) test

# =============================================================================
# CODE QUALITY - Static Analysis & Linting
# =============================================================================
DOC ?= docs/CONTRIBUTING.md
lint-docs: ## Optional: check Markdown prose with slop-lint if installed (DOC=path/to/file.md)
	@if command -v slop-lint >/dev/null 2>&1; then \
		slop-lint --profile doc --counts "$(DOC)"; \
	else \
		echo "slop-lint is not installed; skipping (optional check)"; \
	fi

# =============================================================================
# COMPREHENSIVE VERIFICATION
# =============================================================================
check: ## Run full verification (Spotless, static analysis, tests, coverage)
	$(GRADLE) check

verify: ## Run all checks before merge (Gradle check, mutation test, integration tests, npm check)
	$(GRADLE) check mutationTest integrationTest
	npm run check

# =============================================================================
# DEVELOPMENT COMMANDS
# =============================================================================
dev: start ## Start application in development mode
	@echo "Starting application in development mode..."
	@if [ -f .env ]; then set -a && . ./.env && set +a; fi; \
	exec $(GRADLE) bootRun --args="--spring.profiles.active=dev"

demo: ## One-command demo: PostgreSQL in Docker + app with demo data on http://localhost:8080
	@npm run --silent demo

demo-stop: ## Stop demo containers (data volume is kept)
	$(DOCKER_COMPOSE) --profile dev down

# =============================================================================
# DIAGNOSTICS & VERIFICATION
# =============================================================================
status: ## Show application and database status
	@echo "=== Application Status ==="
	@curl -s -o /dev/null -w "HTTP Status: %{http_code}\n" http://localhost:$(APP_PORT) || echo "Application: Not running"
	@echo "=== Database Status ==="
	@if [ -f .env ]; then \
		set -a && . ./.env && set +a; \
		$(DOCKER_COMPOSE) --profile dev exec -T postgres pg_isready -U $$DB_USER -d $$DB_NAME 2>/dev/null && echo "Database: Ready" || echo "Database: Not ready"; \
	else \
		$(DOCKER_COMPOSE) --profile dev exec -T postgres pg_isready -U memocards_user -d memocards 2>/dev/null && echo "Database: Ready" || echo "Database: Not ready"; \
	fi

# =============================================================================
# DOCKER COMMANDS
# =============================================================================
docker: ## Start application with Docker Compose (dev profile)
	@echo "Starting application with Docker Compose..."
	$(DOCKER_COMPOSE) --profile dev up -d
	@echo "Application started!"
	@echo "Application: http://localhost:$(APP_PORT)"
	@echo "Database: localhost:5432"

docker-stop: ## Stop all Docker Compose services
	@echo "Stopping all Docker Compose services..."
	$(DOCKER_COMPOSE) --profile dev down
	@echo "All services stopped!"

docker-logs: ## Show Docker Compose logs
	$(DOCKER_COMPOSE) --profile dev logs -f app

docker-status: ## Show Docker Compose services status
	@echo "=== Docker Compose Services Status ==="
	@$(DOCKER_COMPOSE) --profile dev ps
	@echo ""
	@echo "=== Application Health Check ==="
	@curl -s -o /dev/null -w "HTTP Status: %{http_code}\n" http://localhost:$(APP_PORT) || echo "Application: Not responding"

# =============================================================================
# INFRASTRUCTURE COMMANDS - Monitoring (Prometheus, Loki, Promtail, Grafana)
# =============================================================================
# Monitoring on a developer machine: everything in docker-compose.infrastructure.yml except Traefik
# (the server's front door on 127.0.0.1:8080, where the dev application listens) and the host exporters.
INFRA_COMPOSE = docker compose -f docker-compose.infrastructure.yml --profile prod
INFRA_SERVICES = docker-socket-proxy prometheus alertmanager loki promtail grafana

infra-up: ## Start monitoring (Prometheus, Alertmanager, Loki, Promtail, Grafana); needs .env
	@echo "Starting monitoring services..."
	GRAFANA_ROOT_URL=http://localhost:3000/grafana/ $(INFRA_COMPOSE) up -d $(INFRA_SERVICES)
	@echo "Monitoring services started!"
	@echo "Grafana: http://localhost:3000/grafana/ (user admin, password from GRAFANA_ADMIN_PASSWORD, default admin)"
	@echo "Prometheus: http://localhost:9090"

infra-down: ## Stop monitoring services
	@echo "Stopping monitoring services..."
	$(INFRA_COMPOSE) down
	@echo "Monitoring services stopped!"

infra-logs: ## Show monitoring services logs
	$(INFRA_COMPOSE) logs -f

infra-status: ## Show monitoring services status
	@echo "=== Monitoring Services Status ==="
	@$(INFRA_COMPOSE) ps

# =============================================================================
# FULL STACK COMMANDS - Application + Infrastructure
# =============================================================================
stack-up: ## Start the application and the monitoring services
	@echo "Starting full stack..."
	@echo "Step 1: Starting application (creates network)..."
	@make docker
	@echo "Step 2: Starting monitoring (uses the network)..."
	@make infra-up
	@echo "✅ Full stack started!"

stack-down: ## Stop full stack (infrastructure first, then app)
	@echo "Stopping full stack..."
	@echo "Step 1: Stopping infrastructure..."
	@make infra-down
	@echo "Step 2: Stopping application..."
	@make docker-stop
	@echo "✅ Full stack stopped!"

stack-status: ## Show full stack status
	@make docker-status
	@echo ""
	@make infra-status

# =============================================================================
# JIB CONTAINERIZATION COMMANDS
# =============================================================================
jib: ## Build Docker image with Jib (local)
	@echo "Building Docker image locally..."
	$(GRADLE) jibDockerBuild
	@echo ""
	@echo "Docker image built successfully!"
	@echo "Available tags:"
	@docker images ghcr.io/apolenkov/memocards --format "  - {{.Repository}}:{{.Tag}} ({{.ID}}, {{.CreatedSince}})"

# The image version comes from git describe --dirty: a changed tracked file would publish "<version>-dirty".
jib-push: ## Build and push Docker image to registry
	@changed="$$(git status --porcelain --untracked-files=no)" || exit 1; \
	if [ -n "$$changed" ]; then \
		echo "jib-push: tracked files have uncommitted changes, commit or restore them first:"; \
		echo "$$changed"; \
		exit 1; \
	fi
	@echo "Building and pushing Docker image..."
	@if [ -f .env ]; then \
		set -a && \
		. ./.env && \
		set +a && \
		$(GRADLE) jib \
			-PGITHUB_TOKEN="$$GITHUB_TOKEN" \
			-PGITHUB_ACTOR="$$GITHUB_ACTOR" \
			-PGITHUB_REPOSITORY="$$GITHUB_REPOSITORY" \
			-PGITHUB_SHA="$$GITHUB_SHA"; \
	else \
		$(GRADLE) jib; \
	fi
	@echo "Docker image pushed successfully!"

docker-images: ## Show available Docker images
	@echo "=== Available Memocards Images ==="
	@docker images ghcr.io/apolenkov/memocards --format "table {{.Repository}}\t{{.Tag}}\t{{.ID}}\t{{.CreatedAt}}"

docker-clean: ## Remove old Docker images (keep latest 3)
	@echo "Cleaning old Docker images..."
	@docker images ghcr.io/apolenkov/memocards --format "{{.ID}}" | tail -n +4 | xargs -r docker rmi -f || true
	@echo "Cleanup completed!"
