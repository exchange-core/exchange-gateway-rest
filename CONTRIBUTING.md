# Contributing

Use JDK 25+ and Maven 3.9+.

## Local checks

Run the same build and test suite that CI runs before opening a pull request against `master`:

```sh
mvn verify
```

- Unit tests (`*Test.java`) run via Maven Surefire (`mvn test`).
- Integration tests (`IT*.java`) run via Maven Failsafe (`mvn verify`).

## Guidelines

- Target Java 25 and keep the codebase free of Lombok — use Java `record`s for immutable DTOs and `org.slf4j.LoggerFactory` for logging.
- Keep pull requests focused on a single issue and include unit or integration tests covering the behavior change or bug fix.
- In the PR description, summarize the change, reference the issue number, and note the checks you ran.
