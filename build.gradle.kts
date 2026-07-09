plugins {
    java
}

group = "com.atomity.keycloak"
version = "1.0.3"
description = "Atomity Passwordless Email OTP Keycloak SPI"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

repositories {
    mavenCentral()
}

dependencies {
    compileOnly("org.keycloak:keycloak-server-spi:26.1.0")
    compileOnly("org.keycloak:keycloak-server-spi-private:26.1.0")
    compileOnly("org.keycloak:keycloak-services:26.1.0")
    compileOnly("org.keycloak:keycloak-model-infinispan:26.1.0")
    
    compileOnly("jakarta.enterprise:jakarta.enterprise.cdi-api:4.0.1")

    compileOnly("jakarta.ws.rs:jakarta.ws.rs-api:3.1.0")
    compileOnly("jakarta.validation:jakarta.validation-api:3.0.2")
    compileOnly("jakarta.inject:jakarta.inject-api:2.0.1")
    
    compileOnly("com.fasterxml.jackson.core:jackson-databind:2.15.2")
    compileOnly("org.jboss.logging:jboss-logging:3.5.0.Final")
    
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testImplementation("org.mockito:mockito-core:5.11.0")
    testImplementation("org.mockito:mockito-junit-jupiter:5.11.0")
    testImplementation("org.keycloak:keycloak-server-spi:26.1.0")
    testImplementation("org.keycloak:keycloak-server-spi-private:26.1.0")
    testImplementation("org.keycloak:keycloak-services:26.1.0")
    testImplementation("org.keycloak:keycloak-model-infinispan:26.1.0")
    testImplementation("jakarta.ws.rs:jakarta.ws.rs-api:3.1.0")
    testImplementation("org.glassfish.jersey.core:jersey-common:3.1.9")
    testImplementation("jakarta.validation:jakarta.validation-api:3.0.2")
    testImplementation("jakarta.inject:jakarta.inject-api:2.0.1")
    testImplementation("com.fasterxml.jackson.core:jackson-databind:2.15.2")
    testImplementation("org.jboss.logging:jboss-logging:3.5.0.Final")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.2")
}

tasks.jar {
    manifest {
        attributes(
            "Implementation-Title" to project.name,
            "Implementation-Version" to project.version,
            "Specification-Title" to "Atomity OTP SPI",
            "Specification-Version" to project.version
        )
    }
}

tasks.test {
    useJUnitPlatform()
}
