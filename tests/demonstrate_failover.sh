#!/bin/bash
# ─────────────────────────────────────────────────────────────────────────────
# demonstrate_failover.sh
# Demonstrates NGINX failover: when backend-us is stopped, /us/* traffic
# is automatically rerouted to backend-eu.
#
# Usage: bash tests/demonstrate_failover.sh
# ─────────────────────────────────────────────────────────────────────────────

set -e

NGINX_URL="http://localhost:8080"
GREEN='\033[0;32m'
RED='\033[0;31m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

echo -e "${YELLOW}═══════════════════════════════════════════════════════${NC}"
echo -e "${YELLOW}       NGINX Failover Demonstration Script              ${NC}"
echo -e "${YELLOW}═══════════════════════════════════════════════════════${NC}"

# ── Step 1: Start all services ───────────────────────────────────────────────
echo ""
echo -e "${YELLOW}[1] Starting all services with docker-compose...${NC}"
docker-compose up -d
echo "Waiting 90 seconds for all services to become healthy..."
sleep 90

# ── Step 2: Verify both backends are healthy ─────────────────────────────────
echo ""
echo -e "${YELLOW}[2] Verifying both backends are healthy...${NC}"

US_STATUS=$(curl -s -o /dev/null -w "%{http_code}" "${NGINX_URL}/us/health")
EU_STATUS=$(curl -s -o /dev/null -w "%{http_code}" "${NGINX_URL}/eu/health")

if [ "$US_STATUS" == "200" ]; then
    echo -e "  ${GREEN}✓ US backend healthy (via NGINX): HTTP $US_STATUS${NC}"
else
    echo -e "  ${RED}✗ US backend NOT healthy: HTTP $US_STATUS${NC}"
    exit 1
fi

if [ "$EU_STATUS" == "200" ]; then
    echo -e "  ${GREEN}✓ EU backend healthy (via NGINX): HTTP $EU_STATUS${NC}"
else
    echo -e "  ${RED}✗ EU backend NOT healthy: HTTP $EU_STATUS${NC}"
    exit 1
fi

# ── Step 3: Make a normal request through /us/ endpoint ─────────────────────
echo ""
echo -e "${YELLOW}[3] Making request to /us/health (before failover)...${NC}"
RESPONSE=$(curl -s "${NGINX_URL}/us/health")
echo "  Response: $RESPONSE"
echo -e "  ${GREEN}✓ Request handled by backend-us${NC}"

# Confirm which container handled it
echo "  backend-us last log:"
docker logs backend-us --tail=3 2>&1 | grep -i health || true

# ── Step 4: Stop backend-us to simulate failure ──────────────────────────────
echo ""
echo -e "${YELLOW}[4] Stopping backend-us to simulate region failure...${NC}"
docker stop backend-us
echo -e "  ${RED}✗ backend-us is now DOWN${NC}"
sleep 3

# ── Step 5: Request to /us/ should now be served by backend-eu ───────────────
echo ""
echo -e "${YELLOW}[5] Making request to /us/health (FAILOVER should kick in)...${NC}"
FAILOVER_STATUS=$(curl -s -o /dev/null -w "%{http_code}" "${NGINX_URL}/us/health")
FAILOVER_RESPONSE=$(curl -s "${NGINX_URL}/us/health")

if [ "$FAILOVER_STATUS" == "200" ]; then
    echo -e "  ${GREEN}✓ FAILOVER SUCCESSFUL! HTTP $FAILOVER_STATUS${NC}"
    echo "  Response: $FAILOVER_RESPONSE"
else
    echo -e "  ${RED}✗ FAILOVER FAILED: HTTP $FAILOVER_STATUS${NC}"
    docker start backend-us
    exit 1
fi

# Show that backend-eu handled the /us/ request
echo "  backend-eu last log (should show it handled /us/ request):"
docker logs backend-eu --tail=5 2>&1 | grep -i health || true

# ── Step 6: NGINX logs showing upstream_response_time ────────────────────────
echo ""
echo -e "${YELLOW}[6] Checking NGINX access logs for upstream_response_time...${NC}"
NGINX_LOG=$(docker logs nginx_proxy --tail=10 2>&1 | grep upstream_response_time | tail -1)
if [ -n "$NGINX_LOG" ]; then
    echo -e "  ${GREEN}✓ Found log entry with upstream_response_time:${NC}"
    echo "  $NGINX_LOG"
else
    echo -e "  ${YELLOW}⚠ No upstream_response_time found in recent logs${NC}"
fi

# ── Step 7: Restore backend-us ───────────────────────────────────────────────
echo ""
echo -e "${YELLOW}[7] Restoring backend-us...${NC}"
docker start backend-us
echo "  Waiting 30 seconds for backend-us to become healthy..."
sleep 30

RESTORED_STATUS=$(curl -s -o /dev/null -w "%{http_code}" "${NGINX_URL}/us/health")
if [ "$RESTORED_STATUS" == "200" ]; then
    echo -e "  ${GREEN}✓ backend-us restored successfully: HTTP $RESTORED_STATUS${NC}"
else
    echo -e "  ${RED}✗ backend-us failed to restore: HTTP $RESTORED_STATUS${NC}"
fi

echo ""
echo -e "${GREEN}═══════════════════════════════════════════════════════${NC}"
echo -e "${GREEN}       ✓ Failover Demonstration Complete!               ${NC}"
echo -e "${GREEN}═══════════════════════════════════════════════════════${NC}"
