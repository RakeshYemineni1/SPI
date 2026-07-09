# Keycloak Setup & Configuration Guide

This document contains step-by-step instructions to set up and configure **Keycloak** to work with the **Atomity Passwordless OTP Authentication** flow.

---

## Table of Contents
1. [SPI Provider Deployment](#1-spi-provider-deployment)
2. [Realm Configuration](#2-realm-configuration)
3. [SMTP (Email) Configuration](#3-smtp-email-configuration)
4. [Confidential Client Setup](#4-confidential-client-setup)
5. [Realm Role Creation](#5-realm-role-creation)
6. [User Profile Attributes Reference](#6-user-profile-attributes-reference)

---

## 1. SPI Provider Deployment

Before configuring the admin console, compile and install the **Atomity Custom REST SPI JAR** into your Keycloak instance.

### Build the Provider
In your Keycloak provider project directory, build the JAR:
```bash
./gradlew clean jar
```
The compiled artifact will be located at:
`build/libs/atomity-keycloak-otp-1.0.1.jar`

### Deploy to Keycloak
1. Copy the built JAR to your Keycloak server's providers directory:
   ```bash
   cp build/libs/atomity-keycloak-otp-1.0.1.jar $KEYCLOAK_HOME/providers/
   ```
2. Rebuild Keycloak to optimize and register the new provider:
   ```bash
   cd $KEYCLOAK_HOME
   ./kc.sh build
   ```
3. Start the Keycloak service:
   ```bash
   ./kc.sh start
   ```

---

## 2. Realm Configuration

We will create a dedicated realm to manage the authentication flow and users.

1. Open the **Keycloak Admin Console**.
2. Click the realm dropdown in the top-left corner (defaults to `master`).
3. Click **Create Realm**.
4. Configure the following settings:
   * **Realm name**: `atomity-customer` (or your preferred realm name).
   * **Enabled**: `ON`
5. Click **Create**.

> [!NOTE]
> If you choose a different realm name than `atomity-customer`, ensure you update the paths and Spring Boot configuration accordingly.

---

## 3. SMTP (Email) Configuration

The OTP authentication flow relies on sending the generated passcode via email. Keycloak requires a configured SMTP server to send these messages.

1. Go to **Realm Settings** in the left sidebar.
2. Select the **Email** tab.
3. Complete the configuration matching your email provider:

| Field | Recommended Value / Description |
| :--- | :--- |
| **From** | `noreply@yourdomain.com` (The sender email address) |
| **From display name** | `Atomity Security` (The name displayed in the user's inbox) |
| **Reply-To** | `support@yourdomain.com` (Optional) |
| **Host** | Your SMTP Server Host (e.g., `smtp.mailtrap.io` or `smtp.gmail.com`) |
| **Port** | `587` (STARTTLS) or `465` (SSL/TLS) |
| **Encryption** | Enable **StartTLS** or **SSL/TLS** based on your port |
| **Authentication** | Toggle **ON** |
| **Username** | Your SMTP Username |
| **Password** | Your SMTP Password / App Password |

4. Scroll down and click **Save**.
5. Test your connection by entering an email in the **Test connection** field and clicking **Test connection**.

---

## 4. Confidential Client Setup

The Spring Boot authentication service interacts with Keycloak via a dedicated client. This client needs **Service Accounts** enabled to authenticate using a client secret.

### 1. Create the Client
1. In the left menu, click **Clients**.
2. Click **Create client**.
3. In the **General settings** wizard, enter:
   * **Client type**: `OpenID Connect`
   * **Client ID**: `atomity-otp-service`
   * **Name**: `Atomity OTP Service`
4. Click **Next**.

### 2. Configure Capability Settings
1. Under **Capability config**, change the default settings:
   * **Client authentication**: `ON` (This makes it a *Confidential* client)
   * **Authorization**: `OFF`
   * **Authentication flow**:
     * **Standard flow**: `OFF` (Disable standard browser authorization redirect)
     * **Direct access grants**: `OFF`
     * **Service accounts roles**: `ON` (Enables the Client Credentials Grant type)
2. Click **Save**.

### 3. Retrieve the Client Secret
1. Select your new client `atomity-otp-service`.
2. Click on the **Credentials** tab.
3. Locate the **Client Secret**.
4. Copy this value. You will need to add it to your Spring Boot `application.yml` config under `keycloak.client-secret`.

---

## 5. Realm Role Creation

The service automatically provisions new users and assigns them a default role called `CUSTOMER`. We must define this role in Keycloak so it can be assigned correctly.

1. In the left menu, click **Realm Roles**.
2. Click **Create role**.
3. In the form, enter:
   * **Role name**: `CUSTOMER`
   * **Description**: `Default role assigned to onboarding customers via OTP login.`
4. Click **Save**.

---

## 6. User Profile Attributes Reference

The OTP system tracks state directly in Keycloak by storing attributes on the user profile. The following attributes are handled automatically by the custom REST SPI and do not require manual creation:

| Attribute Name | Type | Description |
| :--- | :--- | :--- |
| `emailVerified` | Boolean | Managed by Keycloak; set to `true` on JIT provisioning. |
| `onboardingCompleted` | Boolean | Custom attribute; set to `false` for new users. |
| `otp_hash` | String | Base64 encoded SHA-256 hash of the generated OTP code. |
| `otp_expiry` | Long (Epoch ms) | Expiration timestamp of the current OTP (10-minute lifetime). |
| `otp_cooldown` | Long (Epoch ms) | Cooldown timestamp before another OTP can be requested (30-second cooldown). |
| `otp_attempts` | Integer | Number of failed verification attempts (max 3 allowed). |
