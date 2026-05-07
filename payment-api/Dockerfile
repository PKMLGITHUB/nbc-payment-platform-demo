# ─────────────────────────────────────────────────────────────────────────────
# NBC Payment API — Multi-stage Dockerfile
# Build: docker build -t nbc-payment-api:latest .
#
# This Dockerfile is executed by the CI/CD pipeline (BitBucket or GitHub Actions).
# The application code and this file are identical across both environments.
# Only the pipeline YAML that triggers this build differs between platforms.
# ─────────────────────────────────────────────────────────────────────────────

# ── Stage 1: Build ────────────────────────────────────────────────────────────
FROM maven:3.9-eclipse-temurin-11 AS builder

WORKDIR /build

# Cache dependencies layer — only re-downloads when pom.xml changes
COPY pom.xml .
RUN mvn dependency:go-offline -q

# Copy source and build
COPY src ./src
RUN mvn clean package -DskipTests -q && \
    echo "Build complete: $(ls -lh target/nbc-payment-api.jar)"

# ── Stage 2: Runtime ──────────────────────────────────────────────────────────
FROM eclipse-temurin:11-jre-jammy AS runtime

# Security: run as non-root user
RUN groupadd --system appgroup && \
    useradd  --system --gid appgroup --no-create-home appuser

WORKDIR /app

# Copy only the built JAR — no source code in the image
COPY --from=builder /build/target/nbc-payment-api.jar app.jar

# Ownership
RUN chown -R appuser:appgroup /app
USER appuser

# ── Runtime configuration ──────────────────────────────────────────────────────
# All secrets are injected as environment variables at container start:
#   STRIPE_SECRET_KEY   — from GitHub Secrets / AWS Secrets Manager
#   DB_PASSWORD         — from AWS RDS IAM auth / Secrets Manager
#   JWT_SECRET          — from GitHub Secrets / Vault
# NEVER baked into the image.

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=3 \
    CMD curl -f http://localhost:8080/api/v1/payments/health || exit 1

ENTRYPOINT ["java", \
    "-Xms256m", "-Xmx512m", \
    "-Djava.security.egd=file:/dev/./urandom", \
    "-jar", "app.jar"]
