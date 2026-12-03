
# Maven Wrapper Setup

Runway uses Maven 3.9.11 through the Maven Wrapper.

## Generate the wrapper

If Maven is already installed, run:

    mvn wrapper:wrapper -Dmaven=3.9.11

This generates:

- mvnw
- mvnw.cmd
- .mvn/wrapper/maven-wrapper.properties
- .mvn/wrapper/maven-wrapper.jar

Commit all generated wrapper files.

## Windows

Build:

    mvnw.cmd clean verify

Run:

    mvnw.cmd spring-boot:run

## Linux / macOS

Make the wrapper executable:

    chmod +x mvnw

Build:

    ./mvnw clean verify

Run:

    ./mvnw spring-boot:run

The wrapper downloads Maven automatically when needed.
No separate Maven installation is required after generation.
