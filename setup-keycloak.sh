#!/bin/bash
set -e

KC_EXEC="docker exec -i keycloak-dev /opt/keycloak/bin/kcadm.sh"

echo "Waiting for Keycloak to be fully started..."
sleep 10

echo "Logging in to Keycloak..."
$KC_EXEC config credentials --server http://localhost:8080 --realm master --user admin --password admin

for REALM in atomity-customer partners carreer; do
  echo "Creating realm $REALM..."
  $KC_EXEC create realms -s realm=$REALM -s enabled=true || echo "Realm $REALM already exists"
  
  echo "Setting up SMTP for $REALM..."
  $KC_EXEC update realms/$REALM -s 'smtpServer={"host":"atomity-mailhog","port":"1025","from":"noreply@atomity.de"}' || echo "Failed to update SMTP"
  
  echo "Creating CUSTOMER role for $REALM..."
  $KC_EXEC create roles -r $REALM -s name=CUSTOMER || echo "Role CUSTOMER already exists"
  
  echo "Creating client atomity-otp-service for $REALM..."
  $KC_EXEC create clients -r $REALM -s clientId=atomity-otp-service -s enabled=true \
    -s standardFlowEnabled=false -s directAccessGrantsEnabled=false \
    -s serviceAccountsEnabled=true -s publicClient=false \
    -s secret=mysecret || echo "Client already exists"
done

echo "Keycloak setup complete."
