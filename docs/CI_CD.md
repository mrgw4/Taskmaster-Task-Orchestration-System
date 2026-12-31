# CI/CD

## 1. Purpose and scope

Taskmaster uses automated Continuous Integration (CI) and Continuous Delivery (CD) to validate changes, maintain code quality, identify security issues and produce deployable application artifacts.

GitHub Actions is the project's CI/CD platform. The pipeline is designed to support the repository's multiple components independently while also providing integration and full-stack validation.

The CI/CD pipeline will evolve alongside the project. Workflows and checks will be introduced as their corresponding components become available, without requiring the entire application to exist before automated validation is established.

### 1.1 Guiding principles

- **Automated validation:** Changes should be built, analysed and tested automatically.
- **Required checks:** Pull requests targeting protected branches must pass all applicable required checks before merging.
- **Component independence:** The conductor, workers, frontend and supporting infrastructure should have independently executable validation and test workflows.
- **Integration validation:** Components must also be tested together to identify problems that isolated tests cannot detect.
- **Quality assurance:** Static analysis, code quality checks and security scanning form part of the development pipeline.
- **Artifact production:** Successful builds should be capable of producing versioned, reproducible artifacts.
- **Delivery separation:** Building and publishing artifacts does not automatically imply deployment.
- **Incremental adoption:** Pipeline capabilities should be introduced as the relevant application components become available.

### 1.2 Tooling

| Tool | Responsibility |
|---|---|
| GitHub Actions | CI/CD workflow execution and orchestration |
| SonarQube Cloud | Static analysis, code quality and quality gates |
| GitHub CodeQL | Security-focused static code analysis |
| Dependabot | Dependency vulnerability alerts and update proposals |
| Playwright | API testing and browser-based end-to-end testing |
| GitHub Container Registry (GHCR) | Container image storage and distribution |

Additional framework-specific testing, linting and static analysis tools may be introduced for individual components.

### 1.3 Quality standards

Taskmaster maintains high automated testing and code quality standards across all components. Test coverage should be maximised wherever practical, with 100% coverage preferred.

The following requirements apply:

- All required automated tests must pass.
- Each component's unit-test suite must maintain at least **95% branch coverage** where measurable. This is a minimum threshold, not a target.
- Each component's integration-test suite must maintain at least **60% branch coverage** where measurable. This provides a meaningful baseline for integration coverage without requiring integration tests to duplicate the exhaustive branch testing performed by unit tests.
- Coverage should be as close to 100% as reasonably achievable.
- Unit-test and integration-test coverage must be measured and reported independently. Coverage from one suite must not compensate for insufficient coverage in another.
- Coverage thresholds must be enforced during CI rather than reported only.
- Coverage is evaluated independently for each component; aggregate repository coverage must not conceal insufficient coverage in an individual component.
- New changes must maintain or improve existing coverage.
- SonarQube quality gates must pass.
- New critical or high-severity security findings must be resolved before merging, subject to documented exceptions where appropriate.

Coverage thresholds must be enforced independently of SonarQube's quality gates where necessary, ensuring that each component's minimum coverage requirements are reliably applied.

Branch coverage is the primary coverage requirement. Statement, line and function coverage should also be reported where supported by the relevant tooling.

Exclusions from coverage measurement should be limited to code that genuinely cannot be meaningfully tested, such as generated code or certain framework and infrastructure boundaries. Exclusions must not be used to avoid testing application logic.

## 2. Workflow triggers

CI/CD workflows are triggered by repository events, scheduled execution and authorised manual dispatch.

### 2.1 Pushes

Pushes to branches trigger the relevant component validation and testing workflows.

Changes affecting shared interfaces, protocols or multiple components must trigger all relevant dependent checks.

### 2.2 Pull requests

Pull requests targeting `main` trigger all applicable validation and testing workflows.

Required checks must pass before merging. Pull requests must not bypass required CI and code-quality checks.

Documentation-only changes may omit application build and test workflows where appropriate, provided the changes do not affect workflow configuration or other executable project configuration.

### 2.3 Main branch updates

Changes merged into `main` trigger the complete validation suite, including relevant component tests, integration tests and code-quality checks.

This provides final verification of the merged repository state.

### 2.4 Releases

Version tags and GitHub releases trigger release workflows.

Release workflows are responsible for producing and publishing versioned build artifacts. Publishing and deployment requirements are defined separately.

### 2.5 Scheduled execution

Scheduled workflows provide validation independent of repository changes.

- **Daily:** Security analysis and validation of dependency vulnerability information.
- **Weekly:** Broader validation, including the complete automated test suite and integration checks.

Dependency vulnerability monitoring and alerts should remain active independently of scheduled workflow execution. Dependabot is responsible for monitoring dependencies and proposing updates where appropriate.

Scheduled workflows must report failures through GitHub Actions.

### 2.6 Manual execution

Workflows should support authorised manual execution where appropriate.

This allows developers to run complete validation suites, repeat integration testing and investigate issues without requiring a new repository change.

## 3. Workflow organisation

CI/CD workflows are organised into separate responsibilities to support independent component development, parallel validation and complete system integration testing.

### 3.1 Component workflows

Individual components have independently executable build and validation workflows.

These include:

- **Conductor:** Java and Spring Boot build, static analysis and automated testing.
- **Workers:** Python and any subsequently introduced worker implementations, including dependency validation and automated testing.
- **Frontend:** Framework-specific build, static analysis and automated testing when introduced.
- **Infrastructure:** Docker configuration, Compose files and supporting infrastructure validation.

Component workflows should execute independently and in parallel where possible.

### 3.2 Quality and security workflows

Code quality and security analysis are handled through dedicated checks.

These include SonarQube Cloud, GitHub CodeQL, dependency vulnerability scanning and other relevant static analysis tools.

These checks should execute independently of component testing where their requirements permit.

### 3.3 Integration workflows

Integration workflows validate interactions between multiple components.

They include database integration, conductor and worker communication, API integration and eventually complete frontend-to-backend workflows.

Integration tests should depend on the successful completion of relevant component builds and tests.

Changes to shared protocols, interfaces or other cross-component dependencies must trigger all affected validation workflows.

### 3.4 Release workflows

Release workflows are responsible for producing and publishing versioned build artifacts.

These workflows are separate from ordinary component validation and integration testing. Publishing and deployment requirements are defined in their respective sections.

### 3.5 Workflow coordination

Workflows should support independent execution while providing a comprehensive validation result for pull requests and repository updates.

Workflows that are not applicable to a particular change may be skipped. However, all applicable required validation must complete successfully before the aggregate check can pass. Skipped workflows must not conceal failures or prevent required checks from being enforced.

An aggregate required check must report whether all applicable required validation has succeeded. This check is used to enforce merge requirements through GitHub repository rules.

A complete validation run must also be available independently of individual component change detection.

Reusable workflows and shared actions may be introduced where they reduce genuine duplication, but should not add unnecessary abstraction to the initial pipeline.

An aggregate required check must report whether all applicable required validation has succeeded. This check is used to enforce merge requirements through GitHub repository rules.

A complete validation run must also be available independently of individual component change detection.

Reusable workflows and shared actions may be introduced where they reduce genuine duplication, but should not add unnecessary abstraction to the initial pipeline.

## 4. Build and validation

All application components and supporting infrastructure must undergo appropriate build and configuration validation before their automated tests are executed.

CI environments must use the project-defined tool versions and configuration to maintain consistency with local development.

### 4.1 Conductor

The Java conductor must undergo:

- Gradle wrapper and build configuration validation.
- Compilation using the project's configured Java version.
- Dependency resolution and validation.
- Build verification.
- Applicable static analysis and code formatting checks.

### 4.2 Workers

Worker implementations must undergo:

- Dependency installation and validation.
- Syntax and compilation checks where applicable.
- Static analysis and linting.
- Code formatting checks.
- Type checking where supported and adopted by the implementation.

Each worker implementation must be independently buildable and verifiable.

### 4.3 Frontend

When introduced, frontend implementations must undergo:

- Dependency installation and validation.
- Production build validation.
- Static analysis and linting.
- Code formatting checks.
- Type checking where supported by the selected framework.

### 4.4 Infrastructure

Supporting infrastructure must be validated independently of application testing.

This includes:

- Dockerfile validation.
- Docker Compose configuration validation.
- Container build validation where applicable.
- Configuration and environment variable validation.
- Supporting scripts and infrastructure configuration checks.

### 4.5 Shared protocols and interfaces

Shared protocol definitions and interfaces must be validated against their intended structure and usage.

Changes affecting shared definitions must trigger relevant validation for all dependent components.

Where multiple implementations consume the same protocol, validation must account for compatibility between those implementations.

### 4.6 Toolchain consistency

CI must use the tool versions and build configuration established by the project.

Version changes must be deliberate and reflected in the relevant project configuration. CI must not silently substitute different tool versions from those specified by the repository.

## 5. Automated testing

Taskmaster uses multiple layers of automated testing to validate individual components, their interactions and complete application workflows.

Testing must provide confidence in both component correctness and overall system behaviour. All required tests must be repeatable, isolated and executable through CI.

The testing layers are organised by responsibility, allowing failures to be identified and investigated at the appropriate level.

### 5.1 Unit testing

Unit tests verify individual pieces of application logic independently of external infrastructure.

Testing must cover relevant business logic, validation, error handling, boundary conditions and failure cases.

Examples include:

- Conductor business logic, validation and scheduling decisions.
- Worker-side protocol handling and execution logic.
- Requirement matching and capability evaluation.
- Request and Assignment lifecycle transitions.
- Frontend components and application logic when introduced.

Unit tests must be deterministic and repeatable, avoiding external network and database dependencies. Mocks or controlled test doubles may be used where appropriate.

### 5.2 Component integration testing

Component integration tests verify that multiple parts of an individual component operate correctly together.

Examples include:

- Java services interacting with repositories and persistence layers.
- Conductor services interacting with internal scheduling and worker-management components.
- Python worker modules interacting with one another.
- Frontend components interacting with application services and state management.

These tests should exercise real internal component interactions where practical rather than relying exclusively on mocks.

Component integration tests must use controlled test environments and remain isolated from unrelated external services.

### 5.3 Database integration testing

Database integration tests verify that application components interact correctly with the actual persistence layer.

Taskmaster uses PostgreSQL, so database integration tests must execute against a PostgreSQL instance configured for testing rather than an in-memory database substitute.

Testing must cover:

- Creation, retrieval and updating of persistent records.
- Request and Assignment lifecycle persistence.
- Transaction handling and rollback behaviour.
- Data integrity constraints and relationships.
- Recovery of active Requests and Assignments after conductor restart.
- Persistence of results, worker identities and message counters.

Database tests must use isolated test data and leave the database in a predictable state. Tests must not depend on records left behind by previous executions.

### 5.4 Worker and conductor communication testing

Communication integration tests verify that the conductor and independent Worker processes communicate correctly through their WebSocket connections.

These tests must exercise the shared protocol across the actual implementations rather than relying exclusively on mocked messages or simulated communication.

Testing must cover:

- Worker registration, authentication and protocol version negotiation.
- Heartbeat reporting and worker availability.
- Assignment delivery and outcome reporting.
- Acknowledgements and message retransmission.
- Cancellation and worker disconnection.
- Worker reconnection and recovery of in-progress Assignments.
- Rejection of invalid or incompatible protocol messages.

Tests should verify that both sides interpret messages and follow protocol behaviour consistently. They must also cover relevant communication failures and recovery scenarios.

### 5.5 API testing

API tests verify that external clients can interact with Taskmaster through its public API, independently of any frontend implementation.

Testing must cover:

- Submission of valid and invalid Requests.
- Request validation, including Job types and requirement matching.
- Retrieval of Request status and lifecycle information.
- Retrieval of completed results and failure information.
- Handling of queued and expired Requests.
- Cancellation and other supported Request operations.
- Authentication and rejection of unauthorised requests.
- Correct HTTP status codes and response structures.
- `replyAfter` polling behaviour.

API tests should exercise the actual HTTP interface against a controlled test environment. They must verify externally observable behaviour rather than relying on internal implementation details.

### 5.6 Frontend and full-stack end-to-end testing

End-to-end tests verify that Taskmaster operates correctly as a complete application from the perspective of an external user.

When the frontend is introduced, Playwright will be used to automate browser-based testing against a running Taskmaster environment.

The full-stack test environment must include the relevant application components, including:

- Frontend.
- Conductor.
- PostgreSQL.
- At least one independently running Worker.

Docker Compose should be used to provide a reproducible environment for full-stack testing.

Testing must cover:

- Submitting Requests through the frontend.
- Displaying Request status and execution progress.
- Displaying completed results and failure information.
- Handling queued Requests and unavailable Workers.
- Cancellation and other supported user operations.
- Correct behaviour when backend components or Workers encounter errors.
- Communication between the frontend, API, conductor and Workers.

End-to-end tests must validate complete user workflows rather than relying solely on isolated component or API behaviour.

### 5.7 Test environments and execution

Automated tests must execute in reproducible, controlled environments that provide consistent results across local development and CI.

The following requirements apply:

- Test environments must be reproducible and created from project-defined configuration.
- Tests must be isolated and must not depend on execution order or data left by previous runs.
- External services must use controlled test doubles unless they are explicitly part of the test environment.
- Tests validating infrastructure or external integrations must use the actual technologies they are intended to verify.
- Test-created data and resources must be cleaned up, including after failed executions.
- Independent test suites should execute in parallel where practical without interfering with one another.
- CI must retain useful test output and diagnostic information when tests fail.

Test execution must not rely on undocumented local configuration, manually prepared data or services outside the controlled test environment.

## 6. Code quality and security analysis

Taskmaster uses dedicated code quality and security analysis tools to identify issues that may not be detected through compilation or automated testing.

These checks operate independently of application testing and must report their results through GitHub Actions.

The primary tools are:

- **SonarQube Cloud:** Code quality, maintainability, reliability and security analysis.
- **GitHub CodeQL:** Security-focused static analysis.
- **Dependabot:** Dependency vulnerability detection and dependency update management.

Each tool has a distinct responsibility. Their results must not be treated as interchangeable or combined into a single undifferentiated quality score.

### 6.1 SonarQube Cloud

SonarQube Cloud analyses application code for maintainability, reliability and security issues.

Analysis must cover:

- Maintainability issues and code smells.
- Potential bugs and reliability issues.
- Security vulnerabilities and security hotspots.
- Code duplication.
- Excessive complexity.
- Test coverage and coverage changes.

SonarQube quality gates must be enforced through CI and required pull request checks.

Quality requirements should prioritise newly introduced issues while maintaining visibility of existing technical debt. Existing issues must not conceal regressions introduced by new changes.

### 6.2 GitHub CodeQL

GitHub CodeQL provides security-focused static analysis to identify potentially vulnerable code patterns.

CodeQL analysis must:

- Cover supported languages used throughout the repository.
- Execute on pull requests and updates to `main`.
- Run on a scheduled basis to identify newly detectable security issues.
- Report findings through GitHub's security interface.
- Prevent merging when new critical or high-severity security findings remain unresolved, subject to documented exceptions.

CodeQL complements SonarQube Cloud and does not replace general code quality analysis.

### 6.3 Dependabot

Dependabot manages dependency vulnerability detection and update proposals.

It must:

- Monitor project dependencies for known vulnerabilities.
- Generate security alerts for vulnerable dependencies.
- Create dependency update pull requests where appropriate.
- Keep dependencies current without automatically introducing unreviewed changes.
- Require dependency updates to pass the normal CI validation and testing workflows before merging.

Dependency updates must be reviewed and validated through the same quality and security requirements as other code changes.

### 6.4 Quality gates and security requirements

Code quality and security findings must be handled according to their severity and impact.

The following requirements apply:

- Failed SonarQube quality gates must block merging.
- Failed required CodeQL analysis checks must block merging.
- New critical or high-severity security findings must be resolved before merging.
- Critical or high-severity dependency vulnerabilities must be resolved before merging.
- Lower-severity findings and maintainability warnings must be reported and addressed through normal development processes.
- Analysis failures must not be treated as successful checks.

Exceptions may be granted where a finding cannot reasonably be resolved immediately. Exceptions must be documented, justified and reviewed, including any associated risk and intended resolution.

Required quality and security checks must be enforced through GitHub repository rules so that pull requests cannot be merged while mandatory checks remain unsuccessful.

## 7. Artifact production and container publishing

CI/CD workflows are responsible for producing distributable application artifacts and publishing versioned container images.

Taskmaster components may produce independently versioned artifacts to support container deployment, replacement and identification. This does not imply independent release validation or compatibility guarantees. All components remain part of one integrated system.

Artifact production and publishing must remain separate from deployment. Deployment requirements will be defined independently once a target environment has been selected.

### 7.1 Build artifacts

Each application component must produce its appropriate distributable artifact.

These include:

- **Conductor:** Java application package and container image.
- **Python Worker:** Container image.
- **Additional Workers:** Appropriate distributable packages or container images.
- **Frontend:** Production build and container image when introduced.

The following requirements apply:

- Artifacts must be produced from validated source revisions.
- Artifacts must be traceable to their source commit and component version.
- Container images must use consistent naming and versioning conventions.
- Published release versions must be immutable.
- Development builds and release builds must be distinguishable.
- Container images must be built using the Dockerfiles and configuration maintained in the repository.
- Component artifacts may be versioned independently to support deployment and replacement without requiring unrelated components to be rebuilt.

### 7.2 Integration and compatibility requirements

Independent artifact versioning must not bypass system-level validation.

All components remain part of one integrated application, and changes must be validated against their relevant dependencies and interactions.

The following requirements apply:

- Changes affecting a component must trigger all relevant integration and compatibility tests.
- Conductor and Worker implementations must be tested together through their shared protocol.
- Changes to shared protocols or interfaces must trigger validation of all affected components.
- Required integration and compatibility tests must pass before artifacts can be published.
- A failure in any required validation workflow blocks artifact publishing, regardless of which component introduced the failure.
- No component may bypass a failing system-level validation check because its individual tests passed.

A component change that breaks another part of Taskmaster must be treated as a project-wide defect and resolved before publishing.

### 7.3 Development and release artifacts

Development and release artifacts serve different purposes.

Development artifacts support testing and development environments, while release artifacts represent validated component builds intended for distribution or deployment.

The following requirements apply:

- Development artifacts must only be published after the required validation pipeline succeeds.
- Development artifacts must be identifiable by their source revision.
- Release artifacts must use explicit component version identifiers.
- Release artifacts must only be published after all required validation and compatibility checks succeed.
- Publishing a release must not overwrite an existing published version.
- Artifacts intended for deployment must be identifiable and reproducible.

### 7.4 Container registry

GitHub Container Registry (GHCR) is the selected registry for publishing Taskmaster container images.

Published images must:

- Use consistent repository and image naming conventions.
- Include appropriate version and source revision tags.
- Be accessible to the intended consumers.
- Remain associated with their source repository and build revision.

GHCR provides storage and distribution of container images. It does not replace the build, testing or validation responsibilities of GitHub Actions.

## 8. Release management and deployment

This section defines how validated Taskmaster artifacts are versioned, released and prepared for deployment.

Release management ensures that published versions represent known, tested project states. Deployment responsibilities are defined separately so that the release process remains independent of the eventual hosting environment.

### 8.1 Release management

Taskmaster releases represent validated project states and provide identifiable, reproducible versions of the application.

The following requirements apply:

- Releases must be created through GitHub Releases and associated version tags.
- Each release must reference a specific source commit.
- Release artifacts must be traceable to their source revisions and component versions.
- All required CI, integration and compatibility checks must pass before release publication.
- Published release artifacts must correspond to the validated source revision.
- Previously published release artifacts must remain immutable.
- Release notes should document significant changes, fixes and relevant compatibility considerations.

A Taskmaster release may identify a tested combination of independently versioned component artifacts. Project release versions do not require individual component artifacts to share the same version number.

Development builds are handled separately through the artifact publishing process and do not require formal pre-release version identifiers.

### 8.2 Deployment

Taskmaster should be straightforward to deploy and run in a reproducible environment, including for users unfamiliar with the project's internal implementation.

Docker Compose will serve as the primary deployment and orchestration mechanism for the initial project distribution.

The following requirements apply:

- The repository must provide a complete Docker Compose configuration for running Taskmaster and its required dependencies.
- Published container images should be usable where available, avoiding unnecessary local builds.
- Environment-specific configuration must be supplied through documented configuration files or environment variables.
- Secrets and credentials must be supplied securely and must not be committed to the repository.
- Component dependencies, startup requirements and connectivity must be configured appropriately.
- Setup instructions must explain how to configure, start, stop and reset the application.
- The deployment process must use identifiable, validated component artifacts.
- The deployment configuration must support reproducible environments and straightforward updates.

Deployment automation should prioritise reducing the effort required to install, run and update Taskmaster. Additional hosting-specific automation may be introduced when a deployment target is selected.

### 8.3 Release and deployment responsibilities

Release and deployment processes have distinct responsibilities.

**GitHub Actions** is responsible for:

- Building application artifacts and container images.
- Running required validation and compatibility checks.
- Publishing validated artifacts to GHCR.
- Associating published artifacts with their source revisions and component versions.

**Docker Compose** is responsible for:

- Defining the components and dependencies required to run Taskmaster.
- Configuring communication between components.
- Supplying environment-specific configuration.
- Starting, stopping and managing the application containers.

Docker Compose must use identifiable published artifacts where available. It must not bypass the validation and publishing requirements established by CI/CD.

The deployment configuration must make the component versions being used explicit and reproducible.

### 8.4 Updates and recovery

Taskmaster deployment procedures must support straightforward updates while protecting persistent application data.

The following requirements apply:

- Component versions must be identifiable so that users can determine which versions they are running.
- Application updates must not unintentionally remove or overwrite persistent data.
- PostgreSQL data must persist independently of container lifecycles through appropriate persistent storage.
- Database schema changes must include an appropriate migration process.
- Deployment documentation must explain how to back up and restore persistent data.
- Update procedures should support returning to a previously working application version where compatible with the current database state.
- Updates requiring configuration changes or database migrations must document those requirements.

Application rollback must account for database schema compatibility. Reverting application containers must not be assumed to reverse database migrations or restore previous data automatically.

## 9. Pipeline security and maintenance

CI/CD infrastructure must be protected against unauthorised access, credential exposure and unintended workflow execution.

Pipeline configuration and dependencies must also be maintained to ensure continued reliability and security.

### 9.1 Secrets and credentials

Credentials used by CI/CD workflows must be handled securely.

The following requirements apply:

- Secrets must never be committed to the repository.
- GitHub Actions secrets or other appropriate secure credential mechanisms must be used.
- Workflows must receive only the credentials required for their operations.
- Publishing credentials must not be exposed to untrusted pull requests or external contributions.
- Credentials must be rotated when compromised or no longer trusted.
- Short-lived credentials and GitHub-provided authentication mechanisms should be preferred where supported.

GitHub Actions should use its built-in authentication mechanisms for GHCR publishing where possible, avoiding unnecessary permanent registry credentials.

### 9.2 Workflow permissions

GitHub Actions workflows must operate with the minimum permissions necessary to perform their assigned responsibilities.

The following requirements apply:

- Read-only repository access must be the default.
- Write permissions must only be granted to workflows that require them.
- Publishing permissions must be restricted to appropriate branches and release events.
- Third-party actions must be reviewed and pinned to immutable versions or commit SHAs.
- Pull requests from forks must not execute privileged publishing workflows.
- Workflows must not expose privileged credentials or permissions to untrusted code.

### 9.3 Workflow maintenance

CI/CD workflows and their dependencies must be maintained to ensure continued reliability, security and compatibility.

The following requirements apply:

- Workflow dependencies and third-party actions must be kept up to date.
- GitHub Actions versions and runner environments should be reviewed periodically.
- Deprecated actions and obsolete workflow configurations must be replaced.
- Workflow changes must undergo normal pull request review and validation.
- Shared workflow logic and reusable actions may be introduced where they reduce meaningful duplication without adding unnecessary complexity.

### 9.4 Pipeline monitoring and failure reporting

CI/CD workflows must provide clear visibility into validation results and pipeline failures.

The following requirements apply:

- Failed workflows must clearly identify the validation stage that failed.
- Test reports and relevant diagnostic output must be retained where supported.
- Integration failures should provide sufficient information to identify affected components.
- Failed scheduled workflows must be reported rather than silently ignored.
- CI results must be visible through GitHub repository and pull request interfaces.
- Repeated or persistent failures must be investigated and resolved rather than routinely dismissed or bypassed.
- Required workflows that are skipped, fail to start or cannot complete must not be treated as successful validation.

Pipeline monitoring must provide sufficient information to diagnose failures without requiring developers to reproduce every CI failure locally.