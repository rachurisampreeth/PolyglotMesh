# PolyglotMesh

A local multi-language execution workspace built with Java, Spring Boot, GraalVM and React. PolyglotMesh brings standalone Java, Python and JavaScript execution together with cross-language workflows, a live MongoDB catalog and runtime analytics.

## Overview

Running code across multiple languages often requires separate tools, runtimes and service boundaries. PolyglotMesh provides a single interface for executing programs and exploring how Java can orchestrate Python and JavaScript using the GraalVM Polyglot API. Standalone Java programs run in a separate Docker-based execution environment.

## Features

| Workspace | Functionality |
| --- | --- |
| Code Studio | Monaco editor, Java/Python/JavaScript tabs, optional input, console output and execution diagnostics |
| HashMap Audit | Demo and custom workflows; Python modifies a guarded, request-local Java map, including nested objects and arrays |
| Pricing Pipeline | Java product lookup, Python price calculation, Java price checks and JavaScript business-rule validation |
| MongoDB Explorer | Live products and orders with a restricted read-only query interface |
| Execution Analytics | Average and minimum latency for Direct GraalPy, HTTP GraalPy and HTTP Java; saved comparison history |
| Script Library | Persistent script storage, editing, duplication, search, language filters and pagination |

The script library does not impose a fixed script-count cap. The `SnippetCapacityTest` verifies storage and retrieval of 150 independent scripts. Individual scripts have a default 16,000-character limit.

## Architecture

```text
React + Monaco Editor (7070)
              |
           REST API
              |
Spring Boot / Java host (7071)
    |         |          |             |
 GraalPy   GraalJS   Java sandbox   Data services
    |         |       Docker/JDK 21    |       |
 restricted contexts               MongoDB    H2
```

Python and JavaScript execute in fresh restricted contexts backed by a shared GraalVM engine. Standalone Java source is compiled and executed inside a disposable Linux container using JDK 21; it is not executed in the backend JVM. MongoDB stores the product and order catalog, while H2 stores saved scripts, execution records and comparison history.

## Technology stack

- **Frontend:** React, Vite, Monaco Editor, Recharts
- **Backend:** Java, Spring Boot 3.5.16, WebFlux, Spring Data JPA and MongoDB
- **Runtime:** GraalVM Polyglot API, GraalPy, GraalJS, Docker and Eclipse Temurin JDK 21
- **Storage:** MongoDB 8.0 and H2
- **Build and testing:** Maven, npm, JUnit, Node test runner, Postman

## Getting started

### Prerequisites

- GraalVM JDK 25 (the JDK version configured in CI; the project compiles Java source targeting Java 21)
- Maven 3.9 or later
- Node.js 22.12+ or 24 LTS, with npm
- Git and Docker Desktop running Linux containers

Set `JAVA_HOME` to the GraalVM installation and add its `bin` directory to `PATH`. Verify that Maven uses the intended JDK:

```powershell
java -version
mvn -version
node -v
npm -v
docker version
```

### 1. Clone the repository

```powershell
git clone https://github.com/rachurisampreeth/PolyglotMesh.git
cd PolyglotMesh
```

### 2. Prepare Docker and MongoDB

Run from the project root:

```powershell
docker pull eclipse-temurin:21-jdk
docker compose -f compose.mongo.yml up -d --wait
docker compose -f compose.mongo.yml ps
```

The Compose configuration uses `mongo:8.0`, a persistent named volume and loopback port `27017`. The Java runner uses the pre-pulled image without downloading it during execution. On startup the backend inserts missing default catalog documents without overwriting existing ones.

### 3. Start the backend

```powershell
cd backend
mvn spring-boot:run
```

Backend: `http://localhost:7071`

In another PowerShell terminal, verify the backend:

```powershell
Invoke-RestMethod http://localhost:7071/api/health
```

### 4. Start the frontend

From the project root in a separate terminal:

```powershell
cd frontend
npm ci
npm run dev
```

Open **http://localhost:7070**. The frontend and backend bind to loopback by default.

## Code Studio examples

### Java

```java
public class Main {
    public static void main(String[] args) {
        System.out.println(10 + 20);
    }
}
```

### Python

```python
result = 10 + 20
print(result)
```

### JavaScript

```javascript
result = [10, 20].reduce((sum, n) => sum + n, 0);
print(result);
```

Each example produces `30`. Java uses standard output; the guest languages can also return a `result` value. The optional Input panel accepts plain-text stdin for Java and a JSON object for Python or JavaScript.

## Cross-language workflows

### HashMap Audit

In Custom Mode, use the following input and Python code:

```json
{"price": 1500, "quantity": 4, "discount": 10}
```

```python
audit["total"] = audit["price"] * audit["quantity"]
audit["payable"] = round(audit["total"] * (1 - audit["discount"] / 100), 2)
```

Python changes the guarded map backed by Java. Java reads back the updated values (`total: 6000`, `payable: 5400`). The shared map is not serialized between Java and Python; HTTP requests and responses still use JSON.

### Pricing Pipeline

```text
MongoDB product -> Java lookup -> Python calculation
                -> Java price checks -> JavaScript validation
```

Custom Mode input:

```json
{"productId": "p2", "quantity": 2, "discountPercent": 10}
```

Python calculation:

```python
subtotal = input["basePrice"] * input["quantity"]
result = round(subtotal * (1 - input["discountPercent"] / 100), 2)
```

JavaScript validation:

```javascript
result = input.quantity <= input.stock && input.finalPrice >= 0;
```

With the default Keyboard catalog price of INR 1500 and sufficient stock, the calculated quote is INR 2700 and approval is `true`. Java independently enforces stock and price constraints in Custom Mode. The pipeline does not place orders or process payments.

### MongoDB

Python and JavaScript can read the supported collections through `db.find('products')` and `db.find('orders')`. Standalone Java does not receive this proxy or database credentials.

From the project root:

```powershell
docker compose -f compose.mongo.yml exec -T mongodb mongosh polyglotmesh --quiet --eval "db.products.find().toArray()"
Invoke-RestMethod http://localhost:7071/api/data/products
```

Use `MONGODB_URI` to configure an alternative database connection. Do not commit credentials. To stop MongoDB without deleting its data, use `docker compose -f compose.mongo.yml stop`.

### Execution Analytics

The dashboard compares three execution paths using the same catalog snapshot and a fixed single-quote workload. Select 1–20 measured iterations and compare average and minimum times.

| Adapter | Execution path |
| --- | --- |
| Direct GraalPy | Java host invokes Python directly |
| HTTP GraalPy | Loopback HTTP endpoint invokes the same Python workload |
| HTTP Java | Loopback HTTP endpoint executes equivalent Java arithmetic |

Two warm-up calls per adapter are excluded, execution order rotates, and results are checked for equivalence. These are local latency measurements, not a guarantee that one language is always faster. The advanced benchmark API remains available.

## Project layout

```text
backend/           Spring Boot API, execution runtime and services
frontend/          React workspace and editor
compose.mongo.yml  Local MongoDB configuration
samples/           Example programs and catalog data
postman/           API collection and local environment
scripts/           Startup and verification utilities
tests/             Manual test cases and test guide
docs/              Technical documentation
CONTRACTS.md        API and workflow contracts
```

## Testing

With MongoDB running, execute the backend suite:

```powershell
cd backend
mvn test
```

To include the opt-in Docker Java integration tests (runner image required):

```powershell
$env:POLYGLOTMESH_TEST_DOCKER = '1'
mvn test
Remove-Item Env:POLYGLOTMESH_TEST_DOCKER
```

In the frontend directory:

```powershell
npm ci
node --test tests/scriptLibrary.test.js
npm run build
```

Test definitions cover runtime execution, entry-point detection, workflow validation, MongoDB access, benchmark consistency and script persistence. See [API contracts](CONTRACTS.md), [MongoDB setup](docs/MONGODB.md), [Java runtime](docs/JAVA_RUNTIME.md) and [security scope](docs/SECURITY.md).

## Applications and limitations

PolyglotMesh is useful for exploring language interoperability, prototyping cross-language business rules, comparing local runtime paths and running small code examples in a controlled workspace.

The current release targets local use. Standalone Java supports complete single-file programs without external dependencies or interactive terminal sessions. The GraalVM guest contexts restrict host access but share the backend JVM and do not provide dedicated OS-level memory isolation. Docker provides additional isolation for Java, not a hardened multi-tenant security boundary. Public deployment would require stronger isolation, authentication, resource quotas, monitoring and an independent security review. Native-image support is not claimed as a verified feature of this release.

## Maintainer

Sampreeth Rachuri
