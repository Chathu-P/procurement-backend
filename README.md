# Procurement Backend

Spring Boot backend project for a procurement management system. This repository currently contains the application bootstrap and initial package structure; the API controllers and service classes are not implemented yet.

## Technology

- Java 25
- Spring Boot 4.2.0
- Spring MVC
- Maven Wrapper

## Prerequisites

- JDK 25 installed and available on `PATH`
- A terminal with access to the Maven Wrapper included in this repository

Check the installed Java version:

```shell
java -version
```

## Getting started

Run these commands from the project root (the directory containing `pom.xml`).

### Run the application

Windows:

```powershell
.\mvnw.cmd spring-boot:run
```

macOS/Linux:

```shell
./mvnw spring-boot:run
```

The Spring application name is `procurement-backend`. No custom server port or external service configuration is currently defined.

### Build

Windows:

```powershell
.\mvnw.cmd clean package
```

macOS/Linux:

```shell
./mvnw clean package
```

### Run tests

Windows:

```powershell
.\mvnw.cmd test
```

macOS/Linux:

```shell
./mvnw test
```

The existing test is a Spring application-context smoke test.

## Project structure

```text
src/
  main/
    java/com/example/procurement_backend/
      ProcurementBackendApplication.java  Application entry point
      auth/
        api/                               Authentication, user, role, verification API classes
        domain/                            Authentication and user-domain classes
        security/                          Security-related package
        service/                           Authentication, user, and role service classes
      common/                              Shared API, configuration, exception, persistence, and utility packages
      doument/                             Document-related package (currently named `doument`)
      notification/                        Notification-related package
    resources/
      application.yaml                     Spring application configuration
      db/                                   Database resources
      static/                               Static resources
      templates/                            Templates, including email templates
  test/
    java/                                   Automated tests
```

The Java package root is `com.example.procurement_backend`.

## Current implementation status

The project is at an initial scaffold stage. The application entry point and package/class placeholders are present, but the API controllers and service classes do not currently define endpoints or business logic. The current Maven dependencies include Spring MVC and Spring Boot's MVC test support; database integration, authentication/JWT libraries, and API documentation tooling are not configured yet.

The default configuration in `src/main/resources/application.yaml` sets only the Spring application name. Add environment-specific settings and secrets through external configuration rather than committing credentials to the repository.

## Contributing

1. Implement or update code under the relevant package in `src/main/java/com/example/procurement_backend`.
2. Add or update tests under `src/test/java`.
3. Run `test` and `clean package` using the Maven Wrapper before opening a pull request.