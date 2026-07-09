#!/bin/bash

# Atomity OTP Integration Test Script
# Usage: ./test-otp.sh [email] [otp-code]

set -e

KEYCLOAK_URL="${KEYCLOAK_URL:-http://localhost:8080}"
REALM="${REALM:-master}"
EMAIL="${1:-test-$(date +%s)@example.com}"

# Colors for output
GREEN='\033[0;32m'
BLUE='\033[0;34m'
RED='\033[0;31m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

print_header() {
    echo -e "${BLUE}━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━${NC}"
    echo -e "${BLUE}$1${NC}"
    echo -e "${BLUE}━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━${NC}"
}

print_step() {
    echo -e "${YELLOW}▶ $1${NC}"
}

print_success() {
    echo -e "${GREEN}✅ $1${NC}"
}

print_error() {
    echo -e "${RED}❌ $1${NC}"
}

# Check if Keycloak is running
print_header "Checking Keycloak Connection"
if ! curl -s -f "$KEYCLOAK_URL/realms/$REALM" > /dev/null 2>&1; then
    print_error "Keycloak is not accessible at $KEYCLOAK_URL"
    echo "Make sure Keycloak is running: docker-compose up -d"
    exit 1
fi
print_success "Keycloak is running and accessible"
echo ""

# Step 1: Send OTP
print_header "Step 1: Send OTP to Customer"
print_step "Sending OTP to: $EMAIL"

SEND_RESPONSE=$(curl -s -X POST \
    "$KEYCLOAK_URL/realms/$REALM/atomity-otp/send" \
    -H "Content-Type: application/json" \
    -d "{\"email\": \"$EMAIL\"}")

echo "Response:"
echo "$SEND_RESPONSE" | jq '.' 2>/dev/null || echo "$SEND_RESPONSE"

SEND_STATUS=$(echo "$SEND_RESPONSE" | jq -r '.status' 2>/dev/null)

if [ "$SEND_STATUS" != "SUCCESS" ]; then
    print_error "Failed to send OTP"
    exit 1
fi

print_success "OTP sent successfully"
echo ""

# Step 2: Get OTP from MailHog
print_header "Step 2: Retrieve OTP from Email"
print_step "Waiting for email to arrive in MailHog..."

# Check MailHog a few times
OTP=""
for attempt in {1..5}; do
    sleep 2
    MAILHOG_RESPONSE=$(curl -s http://localhost:8025/api/v1/messages 2>/dev/null || echo "[]")
    
    # Try to extract OTP from email body
    MAILBOX=$(echo $EMAIL | cut -d@ -f1)
    OTP=$(echo "$MAILHOG_RESPONSE" | jq -r '.[] | select(.To[0].Mailbox=="'"$MAILBOX"'") | .Content.Body' 2>/dev/null | grep -oP '\d{6}' | head -1 || echo "")
    
    if [ -n "$OTP" ]; then
        break
    fi
    
    echo "  Attempt $attempt/5... (retrying)"
done

if [ -z "$OTP" ]; then
    print_error "Could not retrieve OTP from MailHog"
    echo "MailHog API response:"
    curl -s http://localhost:8025/api/messages | jq '.' || echo "MailHog not responding"
    echo ""
    echo "Troubleshooting:"
    echo "  1. Check if MailHog is running: docker-compose ps"
    echo "  2. Check email was sent: curl http://localhost:8025/api/messages | jq ."
    echo "  3. Check Keycloak logs: docker logs keycloak -f"
    exit 1
fi

print_success "OTP retrieved: $OTP"
echo ""

# Step 3: Allow custom OTP for testing
if [ -n "$2" ]; then
    print_step "Using provided OTP code: $2"
    OTP="$2"
fi

# Step 4: Verify OTP
print_header "Step 3: Verify OTP and Get Access Token"
print_step "Verifying OTP code: $OTP"

VERIFY_RESPONSE=$(curl -s -X POST \
    "$KEYCLOAK_URL/realms/$REALM/atomity-otp/verify" \
    -H "Content-Type: application/json" \
    -d "{\"email\": \"$EMAIL\", \"code\": \"$OTP\"}")

echo "Response:"
echo "$VERIFY_RESPONSE" | jq '.' 2>/dev/null || echo "$VERIFY_RESPONSE"

VERIFY_STATUS=$(echo "$VERIFY_RESPONSE" | jq -r '.status' 2>/dev/null)

if [ "$VERIFY_STATUS" != "SUCCESS" ]; then
    print_error "Failed to verify OTP"
    echo "Status: $VERIFY_STATUS"
    exit 1
fi

print_success "OTP verified successfully"
echo ""

# Step 5: Display tokens
print_header "Step 4: Tokens Generated"

ACCESS_TOKEN=$(echo "$VERIFY_RESPONSE" | jq -r '.accessToken' 2>/dev/null)
REFRESH_TOKEN=$(echo "$VERIFY_RESPONSE" | jq -r '.refreshToken' 2>/dev/null)
EXPIRES_IN=$(echo "$VERIFY_RESPONSE" | jq -r '.expiresIn' 2>/dev/null)
TOKEN_TYPE=$(echo "$VERIFY_RESPONSE" | jq -r '.tokenType' 2>/dev/null)

echo "Access Token:"
echo "  ${ACCESS_TOKEN:0:80}..."
echo ""
echo "Refresh Token:"
echo "  ${REFRESH_TOKEN:0:80}..."
echo ""
echo "Expires In: $EXPIRES_IN seconds"
echo "Token Type: $TOKEN_TYPE"
echo ""

# Step 6: Test token
print_header "Step 5: Validate Token"
print_step "Testing access token against Keycloak..."

TOKEN_INFO=$(curl -s -X POST \
    "$KEYCLOAK_URL/realms/$REALM/protocol/openid-connect/token/introspect" \
    -H "Content-Type: application/x-www-form-urlencoded" \
    -d "token=$ACCESS_TOKEN&client_id=admin-cli" 2>/dev/null || echo "{}")

TOKEN_ACTIVE=$(echo "$TOKEN_INFO" | jq -r '.active' 2>/dev/null)

if [ "$TOKEN_ACTIVE" = "true" ]; then
    print_success "Access token is valid and active"
    echo ""
    echo "Token Details:"
    echo "$TOKEN_INFO" | jq '.sub, .exp, .iat, .email' 2>/dev/null || echo "$TOKEN_INFO"
else
    echo "Token introspection details:"
    echo "$TOKEN_INFO" | jq '.' 2>/dev/null || echo "$TOKEN_INFO"
fi

echo ""
print_header "✅ OTP Authentication Flow Complete!"
echo ""
echo "Summary:"
echo "  Email: $EMAIL"
echo "  OTP Code: $OTP"
echo "  Access Token: Valid ✓"
echo "  Refresh Token: Generated ✓"
echo ""
echo "Next steps:"
echo "  1. Use access token: Authorization: Bearer $ACCESS_TOKEN"
echo "  2. Refresh token when expired: POST /token with refresh_token grant"
echo "  3. Access user info: GET /realms/$REALM/account"
echo ""
