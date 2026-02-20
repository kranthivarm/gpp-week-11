# Distributed Property System — Week 11

A production-grade distributed property listing system with **cross-region replication**, **optimistic locking**, **idempotency**, and **NGINX failover**, built with Spring Boot 3.2, Kafka, PostgreSQL, and Docker Compose.

---

## Architecture

```
          ┌─────────────────────────────────────────────────────────┐
          │                     NGINX (port 8080)                   │
          │  /us/* → backend-us  (failover → backend-eu)           │
          │  /eu/* → backend-eu  (failover → backend-us)           │
          └───────────────┬──────────────────┬───────────────────────┘
                          │                  │
              ┌───────────▼──┐          ┌───▼───────────┐
              │ backend-us   │          │  backend-eu   │
              │ (Spring Boot)│          │ (Spring Boot) │
              └──────┬───────┘          └───────┬───────┘
                     │                          │
              ┌──────▼──────┐           ┌───────▼──────┐
              │   db-us     │           │   db-eu      │
              │ (PostgreSQL)│           │ (PostgreSQL) │
              └─────────────┘           └──────────────┘
                     │    Kafka (property-updates topic)   │
                     └─────────────────────────────────────┘
                            Zookeeper + Kafka broker
```

### Key Design Decisions

- **Single Codebase, Two Deployments**: `backend-us` and `backend-eu` share identical code. The `REGION` environment variable determines each service's behavior (which messages to process, which to skip).
- **Optimistic Locking**: Uses a `version` column with conditional SQL UPDATE (not JPA `@Version` alone) to precisely detect and reject stale writes.
- **Kafka Cross-Region Replication**: Each backend publishes updates to `property-updates`. Consumers filter by `region_origin` to only apply updates from the other region.
- **Idempotency**: `X-Request-ID` UUIDs are stored in a PostgreSQL `idempotency_keys` table. Duplicate requests return 422 with the original response.
- **Stateless Services**: All state lives in PostgreSQL. Backends are horizontally scalable.

---

## Project Structure

```
distributed-property-system/
├── docker-compose.yml          # All services: nginx, kafka, zookeeper, db-us, db-eu, backend-us, backend-eu
├── .env.example                # Environment variable documentation
├── nginx/
│   └── nginx.conf              # Reverse proxy + failover + custom log format
├── seeds/
│   ├── init.sql                # Schema (properties + idempotency_keys tables)
│   ├── seed_us.sql             # 600 US properties (ids 1-600, region_origin='us')
│   └── seed_eu.sql             # 600 EU properties (ids 601-1200, region_origin='eu')
├── backend-us/                 # US region service (Spring Boot)
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/main/java/com/partnr/property/
│       ├── PropertyServiceApplication.java
│       ├── controller/PropertyController.java
│       ├── service/PropertyService.java
│       ├── kafka/
│       │   ├── PropertyEventProducer.java
│       │   └── PropertyEventConsumer.java
│       ├── entity/
│       │   ├── Property.java
│       │   └── IdempotencyKey.java
│       ├── repository/
│       │   ├── PropertyRepository.java
│       │   └── IdempotencyKeyRepository.java
│       ├── dto/
│       │   ├── UpdatePropertyRequest.java
│       │   ├── PropertyResponse.java
│       │   ├── PropertyEvent.java
│       │   └── ReplicationLagResponse.java
│       ├── config/KafkaConfig.java
│       └── exception/
│           ├── ConflictException.java
│           ├── DuplicateRequestException.java
│           ├── PropertyNotFoundException.java
│           └── GlobalExceptionHandler.java
├── backend-eu/                 # EU region service (identical code, REGION=eu)
│   └── ...same structure...
└── tests/
    └── demonstrate_failover.sh
```

---

## Quick Start

### Prerequisites
- Docker Desktop (with Docker Compose v2)
- At least 4 GB RAM available for Docker

### 1. Clone and configure
```bash
cp .env.example .env
# Edit .env if you need custom credentials
```

### 2. Start all services
```bash
docker-compose up -d
```

### 3. Wait for services to become healthy (~90 seconds)
```bash
watch docker-compose ps
# Wait until all services show "healthy"
```

### 4. Verify
```bash
# US backend health
curl http://localhost:8080/us/health

# EU backend health
curl http://localhost:8080/eu/health
```

---

## API Reference

### PUT `/{region}/properties/{id}` — Update a Property

**Headers:**
| Header | Required | Description |
|--------|----------|-------------|
| `Content-Type` | Yes | `application/json` |
| `X-Request-ID` | Recommended | UUID for idempotency |

**Request Body:**
```json
{
  "price": 500000.00,
  "version": 1
}
```

**Responses:**
| Status | Description |
|--------|-------------|
| `200 OK` | Update successful, returns updated property |
| `404 Not Found` | Property does not exist |
| `409 Conflict` | Version mismatch — re-fetch and retry |
| `422 Unprocessable Entity` | Duplicate `X-Request-ID` |

**Example:**
```bash
curl -X PUT http://localhost:8080/us/properties/1 \
  -H "Content-Type: application/json" \
  -H "X-Request-ID: $(uuidgen)" \
  -d '{"price": 500000.00, "version": 1}'
```

**Success Response (200):**
```json
{
  "id": 1,
  "price": 500000.00,
  "bedrooms": 3,
  "bathrooms": 2,
  "regionOrigin": "us",
  "version": 2,
  "updatedAt": "2024-01-01T12:00:00.000Z"
}
```

---

### GET `/{region}/health` — Health Check

```bash
curl http://localhost:8080/us/health
# { "status": "UP", "region": "us", "requestedRegion": "us" }
```

---

### GET `/{region}/replication-lag` — Replication Lag

```bash
curl http://localhost:8080/eu/replication-lag
# { "lag_seconds": 2.5 }
```

---

## Core Requirements Verification

### req-docker-compose
```bash
docker-compose up -d
docker-compose ps  # All 7 services should be "healthy" within 3 minutes
```

### req-database-schema-seeding
```bash
docker exec -it db-us psql -U property_user -d propertydb -c "\d properties"
docker exec -it db-us psql -U property_user -d propertydb -c "SELECT COUNT(*) FROM properties;"
# Should return 600
```

### req-nginx-routing
```bash
curl -I http://localhost:8080/us/health   # backend-us handles it
curl -I http://localhost:8080/eu/health   # backend-eu handles it
docker logs backend-us --tail=5
docker logs backend-eu --tail=5
```

### req-nginx-failover
```bash
bash tests/demonstrate_failover.sh
```

### req-property-update-endpoint
```bash
curl -X PUT http://localhost:8080/us/properties/1 \
  -H "Content-Type: application/json" \
  -H "X-Request-ID: $(uuidgen)" \
  -d '{"price": 750000.00, "version": 1}'
```

### req-kafka-event-publication
```bash
# Watch topic from inside Kafka container
docker exec -it kafka kafka-console-consumer \
  --bootstrap-server localhost:9092 \
  --topic property-updates --from-beginning
```

### req-cross-region-replication
```bash
# Update in US region
curl -X PUT http://localhost:8080/us/properties/2 \
  -H "Content-Type: application/json" \
  -H "X-Request-ID: $(uuidgen)" \
  -d '{"price": 888888.00, "version": 1}'

# Wait 5 seconds, then check EU DB
sleep 5
docker exec -it db-eu psql -U property_user -d propertydb \
  -c "SELECT * FROM properties WHERE id = 2;"
```

### req-replication-lag
```bash
curl http://localhost:8080/eu/replication-lag
```

### req-optimistic-locking
```bash
# First update (version=1 → succeeds, version becomes 2)
curl -X PUT http://localhost:8080/us/properties/3 \
  -H "Content-Type: application/json" \
  -H "X-Request-ID: $(uuidgen)" \
  -d '{"price": 600000.00, "version": 1}'

# Second update with old version=1 (should return 409 Conflict)
curl -X PUT http://localhost:8080/us/properties/3 \
  -H "Content-Type: application/json" \
  -H "X-Request-ID: $(uuidgen)" \
  -d '{"price": 700000.00, "version": 1}'
```

### req-idempotency
```bash
UUID=$(uuidgen)
# First request — succeeds
curl -X PUT http://localhost:8080/us/properties/4 \
  -H "Content-Type: application/json" \
  -H "X-Request-ID: $UUID" \
  -d '{"price": 400000.00, "version": 1}'

# Second request with SAME UUID — returns 422
curl -X PUT http://localhost:8080/us/properties/4 \
  -H "Content-Type: application/json" \
  -H "X-Request-ID: $UUID" \
  -d '{"price": 400000.00, "version": 1}'
```

### req-nginx-log-format
```bash
curl http://localhost:8080/us/health
docker logs nginx_proxy --tail=5
# Look for: upstream_response_time=0.005
```

### req-integration-tests
```bash
bash tests/demonstrate_failover.sh
# Run Spring Boot tests (requires running infrastructure):
cd backend-us && mvn test
```

---

## Conflict Resolution Strategy

When a `409 Conflict` is returned, it means the `version` in your request is outdated. The recommended client resolution flow:

1. **Re-fetch** the current state: `GET /{region}/properties/{id}`
2. **Note** the current `version` in the response.
3. **Retry** the PUT with the latest `version` number.
4. Use a new unique `X-Request-ID` for the retry.

This "optimistic read-modify-write" pattern ensures eventual consistency without distributed locks.

---

## Teardown

```bash
docker-compose down -v   # -v removes named volumes (DB data)
```
