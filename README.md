# PolyglotMesh

A full-stack, multi-language execution environment powered by GraalVM, Spring Boot and React.

PolyglotMesh enables Python and JavaScript execution within a Java application, demonstrating cross-language interoperability, restricted execution contexts and performance monitoring through an interactive web interface.

## Features

- Monaco-based code editor with multiple language tabs
- Python and JavaScript execution
- Java HashMap interoperability
- Cross-language pricing pipeline
- Execution timeouts and output limits
- Mock database explorer
- Persistent script library
- Execution history and performance analytics
- REST APIs and automated tests

## Tech Stack

| Component | Technology |
|---|---|
| Frontend | React, Vite, Monaco Editor, Recharts |
| Backend | Java, Spring Boot, WebFlux |
| Runtime | GraalVM Polyglot |
| Database | H2, Spring Data JPA |
| Build Tools | Maven, npm |
| Testing | JUnit, Postman |

## Getting Started

### Prerequisites

- GraalVM JDK 25 (tested with Oracle GraalVM 25.0.5.1)
- Apache Maven 3.9 or later
- Node.js 22.12+ or 24 LTS
- Git

Configure JAVA_HOME to point to your GraalVM installation and add its bin directory to PATH.

Verify your installations:

```bash
java -version
mvn -version
node -v
npm -v
```

### 1. Clone the repository

```bash
git clone https://github.com/rachurisampreeth/PolyglotMesh.git
cd PolyglotMesh
```

### 2. Start the backend

```bash
cd backend
mvn spring-boot:run
```

Backend: http://localhost:7071

### 3. Start the frontend

Open a second terminal in the project root.

```bash
cd frontend
npm ci
npm run dev
```

Frontend: http://localhost:7070

Open the frontend URL in your browser.

## Quick Example

Select Python in the editor:

```python
a = 10
b = 20
result = a + b
print(result)
```

Or select JavaScript:

```javascript
const a = 10;
const b = 20;
result = a + b;
```

Expected result: 30.

The first execution may take longer due to runtime initialization.

## Architecture

```text
React + Monaco Editor
         |
      REST API
         |
Spring Boot WebFlux
         |
   GraalVM Polyglot
     /          \
  Python      JavaScript

   H2 Database + MongoMock
```

## Testing

Run backend tests:

```bash
cd backend
mvn test
```

Build the frontend:

```bash
cd frontend
npm run build
```

Additional API tests and sample scripts are available in the postman, samples and tests directories.

## Limitations

- Java is supported as an editor-only language.
- Configured for local execution. Public deployment requires additional runtime isolation.
- Restricted contexts are not a substitute for OS-level isolation.
- Dedicated memory isolation is not implemented.
- Native-image compilation is outside the verified release.
- Do not expose the execution API directly to untrusted public users.

## Developer

Maintained by Sampreeth Rachuri.

Portfolio project exploring full-stack development, GraalVM interoperability and runtime sandboxing.
