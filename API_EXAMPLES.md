ATOMITY PASSWORDLESS EMAIL OTP - QUICK START & API EXAMPLES

===============================================================================
QUICK START (5 MINUTES)
===============================================================================

1. BUILD THE PROJECT
   $ cd /home/rakesh/keycloak/providers
   $ gradle clean jar
   
   Output: build/libs/atomity-keycloak-otp-1.0.0.jar

2. DEPLOY TO KEYCLOAK
   $ cp build/libs/atomity-keycloak-otp-1.0.0.jar $KEYCLOAK_HOME/providers/
   $ cd $KEYCLOAK_HOME
   $ ./kc.sh build
   $ ./kc.sh start

3. CONFIGURE KEYCLOAK
   a) Create Client:
      - Admin Console > Realm > Clients > Create
      - Client ID: atomity-otp-service
      - Client Protocol: openid-connect
      - Access Type: Confidential
      - Service Accounts Enabled: ON
      - Save

   b) Create Role (if not exists):
      - Realm > Roles > Create
      - Role Name: CUSTOMER
      - Save

   c) Configure SMTP (if not already done):
      - Realm Settings > Email
      - From: noreply@yourdomain.com
      - Host: smtp.gmail.com (example)
      - Port: 587
      - Enable TLS: ON
      - Username & Password: (as configured)
      - Test connection

4. VERIFY DEPLOYMENT
   $ curl -X OPTIONS \
     http://localhost:8080/realms/master/atomity-otp/send \
     -H "Content-Type: application/json"
   
   Should return 200 OK with CORS headers

5. TEST THE FLOW
   See API Examples below

===============================================================================
API USAGE EXAMPLES
===============================================================================

EXAMPLE 1: REQUEST OTP FOR NEW USER
─────────────────────────────────────────────────────────────────────────────

curl -X POST \
  http://localhost:8080/realms/master/atomity-otp/send \
  -H "Content-Type: application/json" \
  -d '{
    "email": "john@example.com"
  }'

Response (200 OK):
{
  "status": "SUCCESS",
  "message": "OTP sent successfully to john@example.com",
  "retryAfterSeconds": null
}

Action Taken:
  - User account created (if not exists)
  - emailVerified set to true
  - CUSTOMER role assigned
  - OTP generated (6 random digits)
  - OTP stored with 10-minute expiry
  - Email sent with OTP code
  - Resend cooldown (30 seconds) activated

Expected Email:
  From: noreply@yourdomain.com
  To: john@example.com
  Subject: Your Atomity Authentication Code
  Body: Your authentication code is: 123456
        This code will expire in 10 minutes.

═════════════════════════════════════════════════════════════════════════════

EXAMPLE 2: VERIFY OTP AND RECEIVE TOKENS
──────────────────────────────────────────────────────────────────────────────

curl -X POST \
  http://localhost:8080/realms/master/atomity-otp/verify \
  -H "Content-Type: application/json" \
  -d '{
    "email": "john@example.com",
    "code": "123456"
  }'

Response (200 OK):
{
  "status": "SUCCESS",
  "message": "Authentication successful",
  "accessToken": "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCIsImtpZCI6IjEyMzQ1In0.eyJqdGkiOiJhYmMxMjM0NTYiLCJleHAiOjE3MzA4OTAxMjMsIm5iZiI6MCwiaWF0IjoxNzMwODg5ODIzLCJpc3MiOiJodHRwOi8vbG9jYWxob3N0OjgwODAvcmVhbG1zL21hc3RlciIsImF1ZCI6ImF0b21pdHktb3RwLXNlcnZpY2UiLCJzdWIiOiI1Yjc2YzliYi03NTA2LTQyNzQtYTc2Zi1hYmMxMjM0NTY3ODkiLCJ0eXAiOiJCZWFyZXIiLCJhenAiOiJhdG9taXR5LW90cC1zZXJ2aWNlIiwic2Vzc2lvbl9zdGF0ZSI6ImFiYzEyMzQ1NjciLCJwcmVmZXJyZWRfdXNlcm5hbWUiOiJqb2huQGV4YW1wbGUuY29tIiwicmVhbG1fYWNjZXNzIjp7InJvbGVzIjpbIkNVU1RPTUVSIiwiZGVmYXVsdC1yb2xlcyJdfSwiZW1haWwiOiJqb2huQGV4YW1wbGUuY29tIiwiZW1haWxfdmVyaWZpZWQiOnRydWUsIm5hbWUiOiJKb2huIERvZSIsImdpdmVuX25hbWUiOiJKb2huIiwiZmFtaWx5X25hbWUiOiJEb2UifQ.signature...",
  "refreshToken": "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCIsImtpZCI6IjEyMzQ1In0.eyJqdGkiOiJyZWZyZXNoMTIzNDU2IiwiZXhwIjoxNzMwOTc2MjIzLCJuYmYiOjAsImlhdCI6MTczMDg4OTgyMywiYWxnIjoiUlMyNTYiLCJzdWIiOiI1Yjc2YzliYi03NTA2LTQyNzQtYTc2Zi1hYmMxMjM0NTY3ODkiLCJ0eXAiOiJSZWZyZXNoIn0.signature...",
  "expiresIn": 300,
  "tokenType": "Bearer"
}

Tokens Can Be Used For:
  - Access Protected Resources: Authorization: Bearer <accessToken>
  - Refresh Access Token: POST /realms/master/protocol/openid-connect/token
  - Validate at: GET /realms/master/protocol/openid-connect/certs

═════════════════════════════════════════════════════════════════════════════

EXAMPLE 3: RATE LIMITING (TOO MANY REQUESTS)
───────────────────────────────────────────────────────────────────────────

First Request (at T=0):
curl -X POST \
  http://localhost:8080/realms/master/atomity-otp/send \
  -H "Content-Type: application/json" \
  -d '{"email": "jane@example.com"}'

Response: 200 OK (OTP sent)

Second Request (at T=5 seconds):
curl -X POST \
  http://localhost:8080/realms/master/atomity-otp/send \
  -H "Content-Type: application/json" \
  -d '{"email": "jane@example.com"}'

Response (429 Too Many Requests):
{
  "status": "RATE_LIMITED",
  "message": "Too many OTP requests. Please try again later.",
  "retryAfterSeconds": 25
}

HTTP Response Headers:
  HTTP/1.1 429 Too Many Requests
  Retry-After: 25

User Action: Wait 25 seconds, then try again

═════════════════════════════════════════════════════════════════════════════

EXAMPLE 4: INVALID OTP (BRUTE-FORCE PROTECTION)
──────────────────────────────────────────────────────────────────────────

Request 1 (Wrong code):
curl -X POST \
  http://localhost:8080/realms/master/atomity-otp/verify \
  -H "Content-Type: application/json" \
  -d '{"email": "john@example.com", "code": "000000"}'

Response (401 Unauthorized):
{
  "status": "INVALID_OTP",
  "message": "Invalid email or OTP",
  "accessToken": null,
  "refreshToken": null,
  "expiresIn": null,
  "tokenType": null
}

Attempts: 1/3

Request 2 (Wrong code again):
Response: 401 Unauthorized
Attempts: 2/3

Request 3 (Wrong code again):
Response: 401 Unauthorized
Attempts: 3/3

Request 4 (Wrong code again):
Response (401 Unauthorized):
{
  "status": "INVALID_OTP",
  "message": "Invalid email or OTP",
  "accessToken": null,
  "refreshToken": null,
  "expiresIn": null,
  "tokenType": null
}

Action: OTP automatically cleared (4th failure)
User must request new OTP via /send endpoint

═════════════════════════════════════════════════════════════════════════════

EXAMPLE 5: EXPIRED OTP (10-MINUTE TIMEOUT)
──────────────────────────────────────────────────────────────────────────

Request OTP (at T=0):
curl -X POST \
  http://localhost:8080/realms/master/atomity-otp/send \
  -H "Content-Type: application/json" \
  -d '{"email": "alex@example.com"}'

Response: 200 OK

Wait: 10 minutes and 1 second (601 seconds)

Try to Verify (at T=601):
curl -X POST \
  http://localhost:8080/realms/master/atomity-otp/verify \
  -H "Content-Type: application/json" \
  -d '{"email": "alex@example.com", "code": "123456"}'

Response (401 Unauthorized):
{
  "status": "INVALID_OTP",
  "message": "Invalid email or OTP",
  "accessToken": null,
  "refreshToken": null,
  "expiresIn": null,
  "tokenType": null
}

Reason: OTP expired and automatically cleared
User Action: Request new OTP via /send endpoint

═════════════════════════════════════════════════════════════════════════════

EXAMPLE 6: PROGRAMMATIC USAGE (JAVASCRIPT/FETCH)
─────────────────────────────────────────────────────────────────────────────

const REALM = 'master';
const OTP_URL = `http://localhost:8080/realms/${REALM}/atomity-otp`;

async function requestOtp(email) {
  const response = await fetch(`${OTP_URL}/send`, {
    method: 'POST',
    headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({email})
  });
  
  const data = await response.json();
  
  if (response.ok && data.status === 'SUCCESS') {
    console.log('OTP sent successfully');
    return true;
  } else if (response.status === 429) {
    console.log(`Rate limited. Retry after ${data.retryAfterSeconds} seconds`);
    return false;
  } else {
    console.error('Failed to send OTP:', data.message);
    return false;
  }
}

async function verifyOtp(email, code) {
  const response = await fetch(`${OTP_URL}/verify`, {
    method: 'POST',
    headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({email, code})
  });
  
  const data = await response.json();
  
  if (response.ok && data.status === 'SUCCESS') {
    const accessToken = data.accessToken;
    localStorage.setItem('access_token', accessToken);
    console.log('Authentication successful');
    return true;
  } else {
    console.error('OTP verification failed:', data.message);
    return false;
  }
}

async function authenticate(email, userCode) {
  const sent = await requestOtp(email);
  if (!sent) return false;
  
  const verified = await verifyOtp(email, userCode);
  return verified;
}

authenticate('user@example.com', '123456');

═════════════════════════════════════════════════════════════════════════════

EXAMPLE 7: CURL WITH RESPONSE DETAILS
──────────────────────────────────────────────────────────────────────────

Request with verbose output:
curl -v \
  -X POST \
  http://localhost:8080/realms/master/atomity-otp/send \
  -H "Content-Type: application/json" \
  -d '{"email": "test@example.com"}'

Output:
*   Trying 127.0.0.1:8080...
* Connected to localhost (127.0.0.1) port 8080 (#0)
> POST /realms/master/atomity-otp/send HTTP/1.1
> Host: localhost:8080
> Content-Type: application/json
> Content-Length: 34
>
< HTTP/1.1 200 OK
< Content-Type: application/json
< Content-Length: 86
<
{
  "status": "SUCCESS",
  "message": "OTP sent successfully to test@example.com",
  "retryAfterSeconds": null
}

═════════════════════════════════════════════════════════════════════════════

INTEGRATION CHECKLIST
═════════════════════════════════════════════════════════════════════════════

Environment Setup:
  [ ] Keycloak 19+ running
  [ ] Java 21+ available
  [ ] Gradle installed
  [ ] SMTP server accessible
  [ ] Firewall allows 8080 (or configured Keycloak port)

Build & Deploy:
  [ ] Project builds without errors
  [ ] JAR deployed to providers directory
  [ ] Keycloak rebuilt successfully
  [ ] No errors in keycloak.log after startup
  [ ] Service endpoints return 200 on OPTIONS

Configuration:
  [ ] Realm created (or using existing)
  [ ] SMTP configured in realm settings
  [ ] Client "atomity-otp-service" created
  [ ] Role "CUSTOMER" created
  [ ] Test email account ready

Testing:
  [ ] /send endpoint works with valid email
  [ ] OTP email received successfully
  [ ] /verify endpoint works with correct OTP
  [ ] Invalid OTP returns 401
  [ ] Rate limiting returns 429 correctly
  [ ] Tokens can be decoded and validated
  [ ] User attributes persist correctly

Production:
  [ ] HTTPS enforced (not HTTP)
  [ ] Rate limiting at reverse proxy configured
  [ ] Monitoring and alerting setup
  [ ] Log aggregation configured
  [ ] Backup and recovery tested
  [ ] Documentation reviewed
  [ ] Team trained on operation

═════════════════════════════════════════════════════════════════════════════
