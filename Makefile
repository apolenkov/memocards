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
        docker docker-stop docker-logs docker-status jib docker-images docker-clean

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
	@if [ -f .env ]; then set -a && . ./.env && set +a; fi; \
	node scripts/wait-postgres.ts $(DOCKER_COMPOSE) --profile dev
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

verify: ## Run the checks before merge (Gradle check, mutation, integration, browser tests, npm check)
	$(GRADLE) check mutationTest integrationTest browserTest
	npm run check

# =============================================================================
# DEVELOPMENT COMMANDS
# =============================================================================
dev: start ## Start application in development mode
	@echo "Starting application in development mode..."
	@if [ -f .env ]; then set -a && . ./.env && set +a; fi; \
	exec $(GRADLE) bootRun --args="--spring.profiles.active=dev --server.address=127.0.0.1"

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
# JIB CONTAINERIZATION COMMANDS
# =============================================================================
jib: ## Build Docker image with Jib (local)
	@echo "Building Docker image locally..."
	$(GRADLE) jibDockerBuild
	@echo ""
	@echo "Docker image built successfully!"
	@echo "Available tags:"
	@docker images ghcr.io/apolenkov/memocards --format "  - {{.Repository}}:{{.Tag}} ({{.ID}}, {{.CreatedSince}})"

docker-images: ## Show available Docker images
	@echo "=== Available Memocards Images ==="
	@docker images ghcr.io/apolenkov/memocards --format "table {{.Repository}}\t{{.Tag}}\t{{.ID}}\t{{.CreatedAt}}"

docker-clean: ## Remove old Memocards image tags (keep latest 3 distinct images)
	@echo "Cleaning old Docker images..."
	@node --run docker:cleanup:local
	@echo "Cleanup completed!"
