ATOMITY OTP - ARCHITECTURE & DESIGN DOCUMENTATION

===============================================================================
HIGH-LEVEL SYSTEM ARCHITECTURE
===============================================================================

┌─────────────────────────────────────────────────────────────────────────┐
│                          CLIENT APPLICATION                             │
│                    (Web, Mobile, Desktop)                               │
└────────────────────────────────┬────────────────────────────────────────┘
                                 │ HTTPS
                                 ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                         KEYCLOAK SERVER                                  │
│                      (Custom REST SPI)                                  │
│                                                                         │
│  ┌──────────────────────────────────────────────────────────────────┐  │
│  │         AtomityOtpResource (JAX-RS Controller)                   │  │
│  │                                                                  │  │
│  │  POST /send        POST /verify                                  │  │
│  │    │                  │                                          │  │
│  │    ▼                  ▼                                          │  │
│  │  ┌─────────────────────────────────┐                            │  │
│  │  │ UserProvisioningService         │                            │  │
│  │  │  - Get or create user           │                            │  │
│  │  │  - Assign CUSTOMER role         │                            │  │
│  │  │  - Set emailVerified=true       │                            │  │
│  │  └─────────────────────────────────┘                            │  │
│  │         │                                                        │  │
│  │         ▼                                                        │  │
│  │  ┌─────────────────────────────────┐                            │  │
│  │  │ OtpManagementService            │                            │  │
│  │  │  - Generate 6-digit OTP         │                            │  │
│  │  │  - Store in user attributes     │                            │  │
│  │  │  - Validate expiry (10 min)     │                            │  │
│  │  │  - Check cooldown (30 sec)      │                            │  │
│  │  │  - Constant-time comparison     │                            │  │
│  │  │  - Brute-force tracking (3 max) │                            │  │
│  │  └─────────────────────────────────┘                            │  │
│  │         │                │                                       │  │
│  │    /send│                │/verify                               │  │
│  │         ▼                ▼                                       │  │
│  │  ┌─────────────────────────────────┐                            │  │
│  │  │ EmailDispatchService            │                            │  │
│  │  │  - Format HTML email            │                            │  │
│  │  │  - Dispatch via SMTP            │                            │  │
│  │  │  - Handle email failures        │                            │  │
│  │  └─────────────────────────────────┘                            │  │
│  │                                     ┌─────────────────────────┐ │  │
│  │                                     │ TokenMintingService     │ │  │
│  │                                     │  - Create user session  │ │  │
│  │                                     │  - Mint access token    │ │  │
│  │                                     │  - Mint refresh token   │ │  │
│  │                                     │  - Sign with RSA key    │ │  │
│  │                                     └─────────────────────────┘ │  │
│  └──────────────────────────────────────────────────────────────────┘  │
│                          │                                              │
│                          ▼                                              │
│  ┌──────────────────────────────────────────────────────────────────┐  │
│  │              Keycloak Core Components                            │  │
│  │  - User Provider (Database Access)                              │  │
│  │  - Role Provider (Role Management)                              │  │
│  │  - Email Sender Provider (SMTP)                                 │  │
│  │  - Session Manager (User Sessions)                              │  │
│  │  - Token Manager (JWT Signing)                                  │  │
│  └──────────────────────────────────────────────────────────────────┘  │
└────────────────┬──────────────────────────┬────────────────────────────┘
                 │                          │
         SMTP (Email)                   Database
                 │                          │
                 ▼                          ▼
        ┌──────────────────┐      ┌──────────────────┐
        │ SMTP Server      │      │ PostgreSQL/MySQL │
        │ (Gmail, etc.)    │      │ (User Profiles)  │
        └──────────────────┘      └──────────────────┘

===============================================================================
REQUEST/RESPONSE FLOW DIAGRAMS
===============================================================================

FLOW 1: REQUEST OTP (/send)
─────────────────────────────────────────────────────────────────────────

Client                  AtomityOtpResource            Services
  │                             │                        │
  │ POST /send                  │                        │
  │ {email: "user@..."}         │                        │
  ├────────────────────────────►│                        │
  │                             │ getUserByEmail()       │
  │                             ├───────────────────────►│ UserProvisioningService
  │                             │◄───────────────────────┤
  │                             │                        │
  │                             │ (if new user)          │
  │                             │ provisionUserJit()     │
  │                             ├───────────────────────►│ (create + assign role)
  │                             │◄───────────────────────┤
  │                             │                        │
  │                             │ canRequestOtp()        │
  │                             ├───────────────────────►│ OtpManagementService
  │                             │◄───────────────────────┤ (check cooldown)
  │                             │                        │
  │                             │ generateOtp()          │
  │                             ├───────────────────────►│ (SecureRandom 6 digits)
  │                             │◄───────────────────────┤
  │                             │                        │
  │                             │ storeOtp()             │
  │                             ├───────────────────────►│ (set user attributes)
  │                             │◄───────────────────────┤
  │                             │                        │
  │                             │ sendOtpEmail()         │
  │                             ├───────────────────────►│ EmailDispatchService
  │                             │◄───────────────────────┤ (via SMTP)
  │                             │                        │
  │ 200 OK                      │                        │
  │ {status: "SUCCESS"}         │                        │
  │◄────────────────────────────┤                        │
  │                             │                        │

═════════════════════════════════════════════════════════════════════════════

FLOW 2: VERIFY OTP (/verify)
──────────────────────────────────────────────────────────────────────────

Client              AtomityOtpResource           Services
  │                        │                        │
  │ POST /verify           │                        │
  │ {email, code}          │                        │
  ├──────────────────────► │                        │
  │                        │ getUserByEmail()       │
  │                        ├───────────────────────►│ UserProvisioningService
  │                        │◄───────────────────────┤
  │                        │                        │
  │                        │ verifyOtp()            │
  │                        ├───────────────────────►│ OtpManagementService
  │                        │ isOtpValid()           │
  │                        │ constantTimeEquals()   │ (SHA-256 timing-safe)
  │                        │◄───────────────────────┤
  │                        │                        │
  │                        │ (if invalid)           │
  │                        │ incrementFailedAttempts()
  │                        ├───────────────────────►│ (track brute-force)
  │                        │◄───────────────────────┤
  │                        │                        │
  │                        │ (if valid)             │
  │                        │ clearOtp()             │
  │                        ├───────────────────────►│
  │                        │◄───────────────────────┤
  │                        │                        │
  │                        │ mintTokens()           │
  │                        ├───────────────────────►│ TokenMintingService
  │                        │ - createUserSession()  │
  │                        │ - encodeAccessToken()  │
  │                        │ - encodeRefreshToken() │
  │                        │◄───────────────────────┤
  │                        │                        │
  │ 200 OK                 │                        │
  │ {accessToken, ...}     │                        │
  │◄──────────────────────┤                        │
  │                        │                        │

═════════════════════════════════════════════════════════════════════════════

FLOW 3: RATE LIMITING PROTECTION
────────────────────────────────────────────────────────────────────────────

User Makes Request 1
  │ POST /send
  ├─► Check canRequestOtp() ──► otp_cooldown not set ──► ALLOW
  └─► Generate OTP, send email
      Set otp_cooldown = now + 30000ms

User Makes Request 2 (5 seconds later)
  │ POST /send
  ├─► Check canRequestOtp()
  │   otp_cooldown = (T0 + 30000)
  │   current = T0 + 5000
  │   (T0 + 5000) >= (T0 + 30000) ? FALSE
  └─► Return 429 Too Many Requests
      retryAfterSeconds = (30000 - 5000 + 999) / 1000 = 25

User Waits 25 Seconds, Makes Request 3
  │ POST /send (at T0 + 30000)
  ├─► Check canRequestOtp()
  │   (T0 + 30000) >= (T0 + 30000) ? TRUE
  └─► ALLOW - Generate new OTP

═════════════════════════════════════════════════════════════════════════════

FLOW 4: BRUTE-FORCE PROTECTION (3-ATTEMPT MAXIMUM)
──────────────────────────────────────────────────────────────────────────

Request 1: Wrong Code
  verify("wrong") ──► constantTimeEquals() ──► FALSE
  incrementFailedAttempts() ──► otp_attempts = 1
  Return 401 UNAUTHORIZED

Request 2: Wrong Code
  verify("wrong") ──► constantTimeEquals() ──► FALSE
  incrementFailedAttempts() ──► otp_attempts = 2
  Return 401 UNAUTHORIZED

Request 3: Wrong Code
  verify("wrong") ──► constantTimeEquals() ──► FALSE
  incrementFailedAttempts() ──► otp_attempts = 3
  Return 401 UNAUTHORIZED

Request 4: Wrong Code
  verify("wrong") ──► constantTimeEquals() ──► FALSE
  incrementFailedAttempts() ──► otp_attempts = 4
  otp_attempts >= 3 ? TRUE
  clearOtp() ──► Remove all OTP attributes
  Return 401 UNAUTHORIZED

User Must Request New OTP
  /send ──► OTP expired/cleared ──► Generate fresh OTP

═════════════════════════════════════════════════════════════════════════════
