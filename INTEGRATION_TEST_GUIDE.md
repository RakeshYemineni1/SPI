# Manual Integration Testing Guide - Atomity OTP SPI

## Overview
This guide shows how to manually test the OTP (One-Time Password) authentication flow in Keycloak. The SPI provides passwordless authentication via OTP codes sent to email.

## Architecture
- **Endpoint Path**: `/realms/{realm}/atomity-otp`
- **Provider ID**: `atomity-otp`
- **Protocol**: REST API (JSON)
- **Two Endpoints**:
  1. `POST /send` - Generate and send OTP to email
  2. `POST /verify` - Verify OTP and get access token

---

## Prerequisites

1. **Keycloak Running** (should be up from `docker compose up -d`)
   ```bash
   # Check if running
   docker ps | grep keycloak
   ```

2. **MailHog Running** (for email capture)
   ```bash
   # Check mailhog web UI
   curl http://localhost:1025/
   # Or access web UI at http://localhost:8025
   ```

3. **JAR Built** (compile the SPI provider)
   ```bash
   cd /home/rakesh/keycloak/providers
   ./gradlew build
   ```

4. **JAR Deployed** (copy to Keycloak providers folder)
   ```bash
   # Docker: Already in docker-compose.yml volume mount
   # Standalone: Copy to keycloak/providers/
   cp build/libs/atomity-otp-service-*.jar /path/to/keycloak/providers/
   ```

---

## Configuration

### OTP Settings (in OtpConfig)
| Setting | Value | Notes |
|---------|-------|-------|
| OTP Length | 6 digits | Numeric code (000000-999999) |
| Lifetime | 600 seconds (10 min) | Expiry after generation |
| Resend Cooldown | 30 seconds | Min wait between requests |
| Max Failed Attempts | 3 | Before lockout |
| Client ID | `atomity-otp-service` | From env var or default |

### Email Configuration (Keycloak Realm Settings)
Set in Keycloak Admin Console:
- **Realm Settings → Email**
  - Host: `mailhog`
  - Port: `1025`
  - From: `otp@atomity.com`
  - Display Name: `Atomity OTP`

---

## Test Scenario 1: Complete OTP Flow (Happy Path)

### Step 1: Send OTP to Customer Email

**Request:**
```bash
curl -X POST \
  http://localhost:8080/realms/master/atomity-otp/send \
  -H "Content-Type: application/json" \
  -d '{
    "email": "customer@example.com"
  }'
```

**Expected Response (200 OK):**
```json
{
  "status": "SUCCESS",
  "message": "OTP sent successfully to customer@example.com",
  "retryAfterSeconds": null
}
```

**Behind the scenes:**
- ✓ User created (JIT provisioning) if doesn't exist
- ✓ 6-digit OTP generated randomly
- ✓ OTP hashed and stored on user attributes
- ✓ Email sent via MailHog SMTP
- ✓ 30-second cooldown set for resend

### Step 2: Retrieve OTP from MailHog

**Web UI:**
Open http://localhost:8025 and check the latest email. Copy the 6-digit code.

**Or via API:**
```bash
curl http://localhost:8025/api/messages | jq '.[] | select(.To[0].Address=="customer@example.com") | .Content.Body'
```

**Expected in Email:**
```
Your Atomity authentication code is: 123456

This code will expire in 10 minutes.
If you did not request this code, please ignore this email.
```

### Step 3: Verify OTP and Get Token

**Request:**
```bash
curl -X POST \
  http://localhost:8080/realms/master/atomity-otp/verify \
  -H "Content-Type: application/json" \
  -d '{
    "email": "customer@example.com",
    "code": "123456"
  }'
```

**Expected Response (200 OK):**
```json
{
  "status": "SUCCESS",
  "message": "Authentication successful",
  "accessToken": "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9...",
  "refreshToken": "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9...",
  "expiresIn": 300,
  "tokenType": "Bearer"
}
```

### Step 4: Use Access Token (Optional)

**Verify token works with Keycloak:**
```bash
ACCESS_TOKEN="<paste token from verify response>"

curl -X GET \
  http://localhost:8080/realms/master/account \
  -H "Authorization: Bearer $ACCESS_TOKEN"
```

**Expected:** User account details or 200 response

---

## Test Scenario 2: Rate Limiting (Resend Cooldown)

### Send OTP
```bash
curl -X POST http://localhost:8080/realms/master/atomity-otp/send \
  -H "Content-Type: application/json" \
  -d '{"email": "rate@example.com"}'
```

### Immediately Try Again (Within 30 seconds)
```bash
curl -X POST http://localhost:8080/realms/master/atomity-otp/send \
  -H "Content-Type: application/json" \
  -d '{"email": "rate@example.com"}'
```

**Expected Response (429 Too Many Requests):**
```json
{
  "status": "RATE_LIMITED",
  "message": "Too many OTP requests. Please try again later.",
  "retryAfterSeconds": 25
}
```

**Test:** Wait 30+ seconds, then should allow next request

---

## Test Scenario 3: Invalid OTP (Wrong Code)

### Send OTP (e.g., correct code is 123456)
```bash
curl -X POST http://localhost:8080/realms/master/atomity-otp/send \
  -H "Content-Type: application/json" \
  -d '{"email": "invalid@example.com"}'
```

### Verify with Wrong Code
```bash
curl -X POST http://localhost:8080/realms/master/atomity-otp/verify \
  -H "Content-Type: application/json" \
  -d '{
    "email": "invalid@example.com",
    "code": "999999"
  }'
```

**Expected Response (401 Unauthorized):**
```json
{
  "status": "INVALID_OTP",
  "message": "Invalid email or OTP"
}
```

**Result:** No token returned, OTP cleared from user

---

## Test Scenario 4: Expired OTP (After 10 Minutes)

### Send OTP
```bash
curl -X POST http://localhost:8080/realms/master/atomity-otp/send \
  -H "Content-Type: application/json" \
  -d '{"email": "expired@example.com"}'
```

### Wait 600+ seconds (10+ minutes)

### Verify with Correct Code
```bash
curl -X POST http://localhost:8080/realms/master/atomity-otp/verify \
  -H "Content-Type: application/json" \
  -d '{
    "email": "expired@example.com",
    "code": "123456"
  }'
```

**Expected Response (401 Unauthorized):**
```json
{
  "status": "INVALID_OTP",
  "message": "Invalid email or OTP"
}
```

**Result:** Expired OTP is cleared, user must request new one

---

## Test Scenario 5: Missing Email (Invalid Request)

```bash
curl -X POST http://localhost:8080/realms/master/atomity-otp/send \
  -H "Content-Type: application/json" \
  -d '{}'
```

**Expected Response (400 Bad Request):**
Jakarta validation catches missing/invalid email

---

## Test Scenario 6: Non-existent User (Verify)

```bash
curl -X POST http://localhost:8080/realms/master/atomity-otp/verify \
  -H "Content-Type: application/json" \
  -d '{
    "email": "doesnotexist@example.com",
    "code": "123456"
  }'
```

**Expected Response (401 Unauthorized):**
```json
{
  "status": "INVALID_OTP",
  "message": "Invalid email or OTP"
}
```

**Note:** Doesn't reveal if email exists (security best practice)

---

## Debugging

### Check Keycloak Logs
```bash
docker logs keycloak -f --tail=50
```

### Check MailHog Web UI
http://localhost:8025

### Verify OTP Stored on User (Keycloak Admin)
1. Go to Admin Console → Realm → Users → Select user
2. Check "Attributes" tab for:
   - `otp_hash` - Hashed OTP code
   - `otp_expiry` - Expiry timestamp (ms)
   - `otp_cooldown` - Cooldown timestamp (ms)
   - `otp_attempts` - Failed attempt count

### Manually Clear OTP (Admin Console)
1. User → Attributes
2. Delete `otp_hash`, `otp_expiry`, `otp_cooldown`, `otp_attempts`
3. Save

---

## Complete Test Script

Save as `test-otp.sh`:

```bash
#!/bin/bash

KEYCLOAK_URL="http://localhost:8080"
REALM="master"
EMAIL="test-$(date +%s)@example.com"

echo "🔐 Starting OTP Integration Test..."
echo "Email: $EMAIL"
echo ""

# Step 1: Send OTP
echo "1️⃣  Sending OTP..."
SEND_RESPONSE=$(curl -s -X POST \
  "$KEYCLOAK_URL/realms/$REALM/atomity-otp/send" \
  -H "Content-Type: application/json" \
  -d "{\"email\": \"$EMAIL\"}")

echo "Response: $SEND_RESPONSE"
SEND_STATUS=$(echo "$SEND_RESPONSE" | jq -r '.status')

if [ "$SEND_STATUS" != "SUCCESS" ]; then
  echo "❌ Failed to send OTP"
  exit 1
fi

echo "✅ OTP sent successfully"
echo ""

# Step 2: Get OTP from MailHog
echo "2️⃣  Retrieving OTP from MailHog..."
sleep 2  # Wait for email to be received

MAILHOG_RESPONSE=$(curl -s http://localhost:8025/api/messages)
OTP=$(echo "$MAILHOG_RESPONSE" | jq -r '.[] | select(.To[0].Address=="'"$EMAIL"'") | .Content.Body' | grep -oP '\d{6}' | head -1)

if [ -z "$OTP" ]; then
  echo "❌ Failed to retrieve OTP"
  exit 1
fi

echo "OTP Code: $OTP"
echo "✅ OTP retrieved"
echo ""

# Step 3: Verify OTP
echo "3️⃣  Verifying OTP..."
VERIFY_RESPONSE=$(curl -s -X POST \
  "$KEYCLOAK_URL/realms/$REALM/atomity-otp/verify" \
  -H "Content-Type: application/json" \
  -d "{\"email\": \"$EMAIL\", \"code\": \"$OTP\"}")

echo "Response: $VERIFY_RESPONSE"
VERIFY_STATUS=$(echo "$VERIFY_RESPONSE" | jq -r '.status')

if [ "$VERIFY_STATUS" != "SUCCESS" ]; then
  echo "❌ Failed to verify OTP"
  exit 1
fi

echo "✅ OTP verified successfully"
echo ""

# Step 4: Extract and display tokens
ACCESS_TOKEN=$(echo "$VERIFY_RESPONSE" | jq -r '.accessToken')
REFRESH_TOKEN=$(echo "$VERIFY_RESPONSE" | jq -r '.refreshToken')
EXPIRES_IN=$(echo "$VERIFY_RESPONSE" | jq -r '.expiresIn')

echo "4️⃣  Tokens Generated:"
echo "  Access Token: ${ACCESS_TOKEN:0:50}..."
echo "  Refresh Token: ${REFRESH_TOKEN:0:50}..."
echo "  Expires In: $EXPIRES_IN seconds"
echo ""

echo "✅ Full OTP flow completed successfully!"
```

**Run test:**
```bash
chmod +x test-otp.sh
./test-otp.sh
```

---

## Code Flow Summary

```
SendOtp Request
    ↓
JIT Provision User (if doesn't exist)
    ↓
Check Cooldown (Rate limit check)
    ↓
Generate 6-digit OTP
    ↓
Store OTP hash + expiry on user
    ↓
Send Email via MailHog SMTP
    ↓
Return 200 SUCCESS
    
---

VerifyOtp Request
    ↓
Find user by email
    ↓
Check OTP expiry (10 min)
    ↓
Hash provided code
    ↓
Compare with stored hash (constant-time)
    ↓
If valid:
  - Clear OTP from user
  - Mark user verified
  - Mint access + refresh tokens
  - Return 200 with tokens
    
If invalid:
  - Increment failed attempts
  - Return 401 INVALID_OTP
```

---

## Performance Notes

- **OTP Generation**: ~1ms (SecureRandom)
- **Email Send**: ~100-500ms (MailHog)
- **Token Minting**: ~50-100ms (Keycloak)
- **Total Request**: ~200-700ms per endpoint

---

## Security Checks Implemented

✅ OTP hashed with SHA-256 (never stored in plaintext)
✅ Constant-time comparison (prevents timing attacks)
✅ Rate limiting (30s cooldown between requests)
✅ Expiry (10 minute window)
✅ Failed attempt tracking
✅ Case-insensitive, trimmed email
✅ Email validation (RFC 5322)
✅ 6-digit OTP format validation
✅ User enumeration prevention (generic error messages)

---

## Next Steps (After Manual Testing)

1. **Automated Tests**: `./gradlew test`
2. **Load Testing**: Use Apache JMeter/wrk for performance
3. **Integration with UI**: Build React/Angular login form
4. **Production Deploy**: Configure email provider, HTTPS, etc.
