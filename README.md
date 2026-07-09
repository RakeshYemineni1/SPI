# Keycloak Passwordless Email OTP Provider

This is a custom Keycloak REST SPI (Service Provider Interface) extension that enables passwordless email-based OTP (One-Time Password) authentication. It allows client applications to request OTPs and verify them directly via REST endpoints, issuing standard OIDC access and refresh tokens upon successful verification.

---

## What is this used for?

Normally, Keycloak requires users to authenticate using browser-based redirects (e.g., redirecting users to Keycloak's login screens). However, when building native mobile apps (iOS/Android) or single-page applications (SPAs), developers often want:
* **Custom UI**: Designing the login and verification forms completely inside their own application's UI, without redirecting the user to an external web browser.
* **Passwordless Authentication**: Letting users log in securely using just their email and a temporary 6-digit verification code, removing the need to remember or store passwords.
* **Frictionless Onboarding (JIT)**: Automatically creating a new user account in Keycloak if the email is not found, immediately sending them an OTP, and signing them in.

This extension makes this possible by exposing raw JAX-RS REST endpoints (`/send` and `/verify`) directly inside Keycloak. Your custom mobile or web backend can post to these endpoints, receive standard JSON responses, and obtain OIDC access/refresh tokens directly upon successful verification.

---

## Table of Contents
1. [System Architecture](#system-architecture)
2. [Security Design](#security-design)
3. [Working Mechanism & Flows](#working-mechanism--flows)
4. [REST API Documentation](#rest-api-documentation)
5. [Prerequisites & Dependencies](#prerequisites--dependencies)
6. [Build & Deployment](#build--deployment)
7. [Keycloak Administration Setup](#keycloak-administration-setup)
8. [Troubleshooting & Monitoring](#troubleshooting--monitoring)

---

## System Architecture

The extension is designed using a layered, SOLID approach inside Keycloak's server execution context. It implements the `RealmResourceProviderFactory` and `RealmResourceProvider` interfaces to register custom endpoints.

### High-Level Component Layout

```
+-----------------------------------------------------------------------------------+
|                                 CLIENT APPLICATION                                |
|                              (Mobile App or Custom SPA)                             |
+--------------------------+---------------------------+----------------------------+
                           |                           ^
                           | 1. POST /send             | 6. Token Response
                           |    (Request OTP)          |    (JWTs Issued)
                           v                           |
+--------------------------+---------------------------+----------------------------+
| KEYCLOAK SERVER CONTEXT                                                           |
|                                                                                   |
|  +-----------------------------------------------------------------------------+  |
|  | Custom REST SPI Provider                                                    |  |
|  |                                                                             |  |
|  |  AtomityOtpResource (JAX-RS Endpoint Controller)                            |  |
|  |                                                                             |  |
|  |     +-------------------------+         +----------------------------+      |  |
|  |     | UserProvisioningService |         | OtpManagementService       |      |  |
|  |     |  - Get/Create user      |         |  - Generate 6-digit OTP    |      |  |
|  |     |  - Assign CUSTOMER role |         |  - Hashing & timing checks |      |  |
|  |     +------------+------------+         +-------------+--------------+      |  |
|  |                  |                                    |                     |  |
|  |                  v                                    v                     |  |
|  |     +------------+------------+         +-------------+--------------+      |  |
|  |     | EmailDispatchService    |         | TokenMintingService        |      |  |
|  |     |  - Render HTML email    |         |  - Register User Session   |      |  |
|  |     |  - Send OTP code        |         |  - Sign OIDC Access Token  |      |  |
|  |     +------------+------------+         +-------------+--------------+      |  |
|  +------------------|------------------------------------|---------------------+  |
|                     |                                    |                        |
|                     v (Delegates to Core SPIs)           v (Delegates to Core)    |
|  +------------------|------------------------------------|---------------------+  |
|  | Keycloak Core Engine                                                        |  |
|  |  - User/Role Database Providers                    - User Session Registry  |  |
|  |  - Email Sender Provider                           - Token Signer Manager   |  |
|  +------------------|------------------------------------|---------------------+  |
+---------------------|------------------------------------|------------------------+
                      |                                    |
                      v                                    v
            +---------+---------+                +---------+---------+
            |  SMTP MAIL SERVER |                | KEYCLOAK DATABASE |
            |  (Sends OTP Code) |                | (Saves User State)|
            +-------------------+                +-------------------+
```


### Core Architecture Components

1. **AtomityOtpResourceProviderFactory & Entrypoint**: Bootstraps the SPI provider and binds the REST path.
2. **AtomityOtpResource (JAX-RS Endpoint)**: Exposes endpoints for sending and verifying OTP codes.
3. **UserProvisioningService**: Locates users by email. If the user does not exist, it performs Just-in-Time (JIT) registration, automatically flagging their email as verified and assigning the default `CUSTOMER` role.
4. **OtpManagementService**: Manages the life cycle of OTPs including secure generation, expiration, resend cooldowns, and brute-force tracking using custom user attributes.
5. **EmailDispatchService**: Renders the OTP email template and sends it using Keycloak's built-in SMTP provider.
6. **TokenMintingService**: Mints OIDC-compliant access tokens, refresh tokens, and registers sessions on successful OTP verification.

---

## Security Design

The SPI implementation enforces several security controls to guarantee authentication integrity:

* **Cryptographically Secure Generation**: OTP codes are generated using Java's `SecureRandom` to prevent predictability.
* **Timing Attack Immunity**: OTP code validation is performed using a SHA-256 hash comparison and verified using constant-time evaluation (`MessageDigest.isEqual`).
* **Brute-Force Protection**: Each generated OTP has a maximum limit of 3 failed verification attempts. On the 4th failure, the OTP is automatically cleared from the user profile, requiring a new OTP to be requested.
* **Resend Cooldown Rate Limiting**: Users can only request one OTP every 30 seconds. Repeated requests within the cooldown window are rejected with an HTTP `429 Too Many Requests` status, indicating the number of seconds remaining before a retry is allowed.
* **Secure Storage**: OTP values are hashed (SHA-256) prior to being saved in Keycloak's database user attributes to prevent disclosure in database logs or backups.

---

## Working Mechanism & Flows

### 1. Request OTP Flow (/send)
1. Client submits email.
2. **UserProvisioningService** searches for the user. If missing, a new user profile is created with the `CUSTOMER` role.
3. **OtpManagementService** checks if the resend cooldown has elapsed.
4. A secure 6-digit OTP is generated.
5. The SHA-256 hash of the OTP, its expiration time (10 minutes), cooldown time (30 seconds), and failed attempts counter (set to 0) are saved as attributes on the user record.
6. **EmailDispatchService** sends the OTP code to the user's email via SMTP.
7. Return `200 OK` on success.

### 2. Verify OTP Flow (/verify)
1. Client submits email and the OTP code.
2. **UserProvisioningService** fetches the user record.
3. **OtpManagementService** checks if the stored OTP has expired or has been cleared.
4. The input code is hashed and compared to the stored hash using a timing-safe comparator.
5. If the comparison fails, the failed attempts count is incremented. If it reaches 3, the OTP is cleared.
6. If the comparison succeeds, the OTP attributes are cleared to prevent reuse.
7. **TokenMintingService** creates an active UserSession in Keycloak, signs standard OIDC tokens (access token and refresh token) using the realm's active RSA signing key, and returns them in the response.

---

## REST API Documentation

For the complete interactive API contract details, see the [OpenAPI 3.0 Specification (openapi.yaml)](file:///media/rakesh/NewVolume/Atomity/auth-otp/openapi.yaml) file.

Base Path: `/realms/{realm}/atomity-otp`

### 1. Send OTP
Request a new OTP to be sent to the user's email.

* **Method**: `POST`
* **Path**: `/send`
* **Request Body**:
  ```json
  {
    "email": "user@example.com"
  }
  ```
* **Response (Success - 200 OK)**:
  ```json
  {
    "status": "SUCCESS",
    "message": "OTP sent successfully to user@example.com",
    "retryAfterSeconds": null
  }
  ```
* **Response (Rate Limited - 429 Too Many Requests)**:
  ```json
  {
    "status": "RATE_LIMITED",
    "message": "Too many OTP requests. Please try again later.",
    "retryAfterSeconds": 24
  }
  ```
* **Response (SMTP Dispatch Failure - 500 Internal Server Error)**:
  ```json
  {
    "status": "EMAIL_FAILED",
    "message": "Failed to send OTP email. Please try again.",
    "retryAfterSeconds": null
  }
  ```

### 2. Verify OTP
Submit the received OTP code to authenticate the user and obtain session tokens.

* **Method**: `POST`
* **Path**: `/verify`
* **Request Body**:
  ```json
  {
    "email": "user@example.com",
    "code": "123456"
  }
  ```
* **Response (Success - 200 OK)**:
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
* **Response (Invalid/Expired OTP - 401 Unauthorized)**:
  ```json
  {
    "status": "INVALID_OTP",
    "message": "Invalid email or OTP",
    "accessToken": null,
    "refreshToken": null,
    "expiresIn": null,
    "tokenType": null
  }
  ```

---

## Prerequisites & Dependencies

### System Requirements
* **Java**: JDK 21 or later.
* **Keycloak Compatibility**: Keycloak versions 19 through 26+.

### Dependencies
All compiled dependencies are configured as `compileOnly` in the build file to prevent package conflicts when running inside Keycloak:

* Keycloak SPI API (`keycloak-server-spi`, `keycloak-server-spi-private`, `keycloak-services`)
* Jakarta RESTful Web Services API (`jakarta.ws.rs-api`)
* Jakarta Validation API (`jakarta.validation-api`)
* JBoss Logging (`jboss-logging`)
* Jackson Databind (`jackson-databind`)

---

## Build & Deployment

### 1. Build the Provider JAR
Run the following build command in the provider's directory:
```bash
gradle clean jar
```
The compiled output jar will be located at:
`build/libs/atomity-keycloak-otp-1.0.1.jar`

### 2. Deploy to Keycloak Server
1. Copy the JAR to your Keycloak server's providers folder:
   ```bash
   cp build/libs/atomity-keycloak-otp-1.0.1.jar $KEYCLOAK_HOME/providers/
   ```
2. Re-optimize the Keycloak installation to register the provider:
   ```bash
   cd $KEYCLOAK_HOME
   ./kc.sh build
   ```
3. Restart the Keycloak server instance:
   ```bash
   ./kc.sh start
   ```

---

## Keycloak Administration Setup

To successfully execute the OTP flow, configure your Keycloak realm using the administrative panel.

### 1. Realm Setup
Create or select the realm where users will be registered (e.g., `atomity-customer`).

### 2. SMTP Settings
In **Realm Settings** > **Email**, configure your SMTP host, port, and security settings. The provider uses Keycloak's active SMTP config to send email notifications.

### 3. Client Setup
Create a client inside the realm to identify your service integration:
* **Client ID**: `atomity-otp-service`
* **Access Type**: Confidential (Client Authentication: `ON`)
* **Standard Flow**: Disabled (`OFF`)
* **Service Accounts Enabled**: Enabled (`ON`)
* **Direct Access Grants**: Disabled (`OFF`)

Copy the generated client credentials secret from the **Credentials** tab to configure your Spring Boot connection.

### 4. Create CUSTOMER Role
Go to **Realm Roles** > **Create Role** and add the role named `CUSTOMER`. This role is assigned dynamically to new users provisioned via the OTP flow.

---

## Troubleshooting & Monitoring

### Location of Logs
Keycloak outputs all extension logs to its standard logger:
* Log file: `$KEYCLOAK_HOME/logs/keycloak.log` (depending on your setup) or stdout.

### Enable Debug Mode
To enable debugging output for the custom provider, add the following logger category to your Keycloak configuration:
```yaml
logger:
  com.atomity.keycloak.otp:
    level: DEBUG
```

### Common Issues
* **Provider Not Found**: Ensure the JAR file was placed in the correct `providers/` directory and that Keycloak was successfully rebuilt using `./kc.sh build`.
* **Email Not Sent**: Verify your SMTP configuration under Realm Settings > Email and execute the test email action to check connectivity.
* **404 Endpoint Not Found**: Ensure your client ID is named exactly `atomity-otp-service` and that you are using the correct realm name in the URL path.
