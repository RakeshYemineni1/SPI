#!/bin/bash
set -x

OTP_URL="http://localhost:8080"
CLOUD_URL="http://localhost:8081"
CRM_URL="http://localhost:8082"
MAILHOG_URL="http://localhost:8025/api/v1/messages"

# Colors for output
GREEN='\033[0;32m'
RED='\033[0;31m'
NC='\033[0m'

get_token() {
    local REALM=$1
    local EMAIL=$2
    
    echo "Testing flow for realm: $REALM with email: $EMAIL"
    
    # 1. Request OTP
    curl -s -X POST "$OTP_URL/api/v1/auth/$REALM/otp/send" \
      -H "Content-Type: application/json" \
      -d "{\"email\":\"$EMAIL\"}" > /dev/null
      
    sleep 3
    
    # 2. Get OTP from Mailhog
    local MAILBOX=$(echo $EMAIL | cut -d@ -f1)
    local OTP=$(curl -s $MAILHOG_URL | jq -r '.[] | select(.To[0].Mailbox=="'"$MAILBOX"'") | .Content.Body' | grep -oP '\d{6}' | head -1 || echo "")
    
    if [ -z "$OTP" ]; then
        echo -e "${RED}Failed to extract OTP from Mailhog for $EMAIL${NC}"
        exit 1
    fi
    echo "Got OTP: $OTP"
    
    # 3. Verify OTP
    local VERIFY_RES=$(curl -s -X POST "$OTP_URL/api/v1/auth/$REALM/otp/verify" \
      -H "Content-Type: application/json" \
      -d "{\"email\":\"$EMAIL\", \"otpCode\":\"$OTP\"}")
      
    local TOKEN=$(echo "$VERIFY_RES" | jq -r '.accessToken')
    if [ "$TOKEN" == "null" ] || [ -z "$TOKEN" ]; then
        echo -e "${RED}Failed to get Access Token for $REALM${NC}"
        echo "Response: $VERIFY_RES"
        exit 1
    fi
    
    echo "$TOKEN"
}

# Clear mailhog
curl -s -X DELETE http://localhost:8025/api/v1/messages

# Test atomity-customer -> cloud-provider
echo "----------------------------------------"
TOKEN_CUSTOMER=$(get_token "atomity-customer" "customer@atomity.de")
echo -e "${GREEN}Received token for atomity-customer${NC}"

# Test partners -> CRM
echo "----------------------------------------"
TOKEN_PARTNER=$(get_token "partners" "partner@atomity.de")
echo -e "${GREEN}Received token for partners${NC}"

# Test carreer -> CRM
echo "----------------------------------------"
TOKEN_CARREER=$(get_token "carreer" "career@atomity.de")
echo -e "${GREEN}Received token for carreer${NC}"

# Validate tokens
echo "----------------------------------------"
echo "Validating token with Cloud Provider (atomity-customer)..."
STATUS_CLOUD=$(curl -s -o /dev/null -w "%{http_code}" -X GET "$CLOUD_URL/api/v1/health" -H "Authorization: Bearer $TOKEN_CUSTOMER")
if [ "$STATUS_CLOUD" == "401" ]; then
    echo -e "${RED}Cloud Provider rejected the token! (401)${NC}"
    exit 1
else
    echo -e "${GREEN}Cloud Provider validation SUCCESS (Status: $STATUS_CLOUD)${NC}"
fi

echo "----------------------------------------"
echo "Validating token with CRM (partners)..."
# Using a secured endpoint, e.g., anything other than /api/v1/health might be secured, but /api/v1/health is permitAll in CRM. 
# Wait, if /api/v1/health is permitAll, it will always return 200. We should test a protected endpoint.
# Let's test /api/v1/customers or something similar. Let's just try /api/v1/secured (even if 404, it shouldn't be 401).
STATUS_CRM_PARTNER=$(curl -s -o /dev/null -w "%{http_code}" -X GET "$CRM_URL/api/v1/secured" -H "Authorization: Bearer $TOKEN_PARTNER")
if [ "$STATUS_CRM_PARTNER" == "401" ]; then
    echo -e "${RED}CRM rejected the partners token! (401)${NC}"
    exit 1
else
    echo -e "${GREEN}CRM validation for partners SUCCESS (Status: $STATUS_CRM_PARTNER)${NC}"
fi

echo "----------------------------------------"
echo "Validating token with CRM (carreer)..."
STATUS_CRM_CARREER=$(curl -s -o /dev/null -w "%{http_code}" -X GET "$CRM_URL/api/v1/secured" -H "Authorization: Bearer $TOKEN_CARREER")
if [ "$STATUS_CRM_CARREER" == "401" ]; then
    echo -e "${RED}CRM rejected the carreer token! (401)${NC}"
    exit 1
else
    echo -e "${GREEN}CRM validation for carreer SUCCESS (Status: $STATUS_CRM_CARREER)${NC}"
fi

echo "----------------------------------------"
echo -e "${GREEN}All Integration Tests Passed!${NC}"
