# Keycloak Custom SPI: Comprehensive Guide

## 1. What This Service Is About
The Custom Keycloak SPI (Service Provider Interface) acts as the deeply-integrated brain for the OTP passwordless architecture. Instead of managing passwords, this SPI intercepts Keycloak's core authentication workflows and forces the system to rely on email-based One-Time Passwords. 

It handles generating 6-digit OTP codes, securely storing them, and dispatching the raw email payloads to the SMTP server. It acts as the bridge between Keycloak's Identity Management and the `auth-otp` Spring Boot API.

## 2. How It Processed Originally (The Flawed State)
Initially, the SPI was highly unoptimized and caused several critical race conditions:
1. **The DB Insertion Flaw:** When an OTP was requested via `AtomityOtpResource`, the SPI immediately created a hardcoded `UserModel` in the Keycloak SQL database. 
2. **The Cleanup Timer Crash:** Because these users were permanently added to the database *before* they proved ownership of the email, the database was at risk of filling up with spam. To mitigate this, a custom Keycloak `TimerProvider` was built (`UnverifiedUserCleanupTask`). This timer frequently crashed with `Transaction is not active` errors because it lacked proper transactional boundaries.
3. **The Race Condition:** Because the user was created prematurely in the database, the `auth-otp` Spring Boot app was entirely unable to tell if a user was "new" or "existing" at the moment of verification, breaking the entire NATS outbox event system.

## 3. What We Changed
We entirely overhauled the SPI to embrace high-performance caching and **JIT (Just-In-Time) Provisioning**:
- **Infinispan Cache Migration:** We ripped out the `HashMap` and database storage and moved all OTPs to Keycloak's highly optimized, distributed cache via the `SingleUseObjectProvider`.
- **Dynamic User Mocking:** We implemented a `java.lang.reflect.Proxy` to mock the `UserModel` at runtime. This allows us to dispatch emails *without* ever touching the database.
- **Timer Annihilation:** We deleted the crashing `UnverifiedUserCleanupTask` and all of its scheduling logic. 
- **Professional Email Templates:** We deleted the clunky HTML email body in `EmailDispatchService` and forced Keycloak to send a highly-secure, professional plain-text email (similar to Amazon or Google Auth).
- **Transactional Consistency:** By utilizing Infinispan, Keycloak natively handles OTP expiration (e.g., automatically deleting the code after 5 minutes) without any manual timers.

## 4. How It Works Now
1. **The Request:** The Spring Boot API calls the SPI's internal REST endpoint `/realms/{realm}/otp/send`.
2. **Infinispan Storage:** The SPI generates a secure 6-digit code. Instead of creating a user, it places the code directly into the fast `Infinispan` cache under the user's email address with a strict 5-minute Time-To-Live (TTL).
3. **Email Dispatch:** A Java Proxy mocks the `UserModel` in memory, tricking Keycloak's internal email dispatcher into sending the OTP template without an actual database record.
4. **The Verification (JIT):** When the Spring Boot API calls `/realms/{realm}/otp/verify`, the SPI checks the `Infinispan` cache. If the code matches, it permanently provisions the Keycloak user in the SQL database *exactly* at that millisecond. 

This guarantees zero spam in the database, eliminates crashing timers, and ensures that the NATS outbox processor correctly registers the user as "brand new"!
