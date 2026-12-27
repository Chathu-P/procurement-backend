# Procurement Backend

Spring Boot backend project for a procurement management system. The backend contains authentication, user and supplier modules, plus the Phase 1–2 procurement workflow APIs.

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

The Spring application name is `procurement-backend`. PostgreSQL connection settings are configured in `src/main/resources/application.properties`; use environment-specific values for non-local environments.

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

Tests include the Spring application-context smoke test and focused workflow service tests.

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
      supplier/                            Supplier master-record module
      workflow/                            Procurement workflow module (API, domain, DTO, repository, service)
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

## Database setup

The application uses PostgreSQL with `spring.jpa.hibernate.ddl-auto=validate`. Create the database schema and seed/reference data by following the instructions in `procurement_db_setup.sql` before starting the application. The setup script defines the request, line-item, and workflow timeline tables as well as immutable trigger-written audit snapshots in the `audit` schema.

## Procurement workflow API

Phase 1–2 endpoints are rooted at `/api/workflow/requests`. They support permission-filtered listing, request submission, budget verification, and committee approval, rejection, or recall. A recalled request remains locked; corrections are submitted as a new request.

The backend uses permission codes rather than role names to authorize actions. Workflow persistence and business rules live in the `workflow` module; other modules should integrate through APIs/services rather than directly coupling their persistence layers.

## Contributing

1. Implement or update code under the relevant package in `src/main/java/com/example/procurement_backend`.
2. Add or update tests under `src/test/java`.
3. Run `test` and `clean package` using the Maven Wrapper before opening a pull request.