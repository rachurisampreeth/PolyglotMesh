# Local MongoDB setup

Run from the PolyglotMesh project root with Docker Desktop using Linux containers:

```powershell
docker compose -f compose.mongo.yml up -d --wait
docker compose -f compose.mongo.yml exec -T mongodb mongosh --quiet --eval "db.adminCommand({ping:1})"
```

Start the Spring Boot backend. It connects to `mongodb://127.0.0.1:27017/polyglotmesh` by default, inserts missing seed records (`p1`–`p3`, `o1`–`o2`) on startup, and fails startup if MongoDB cannot be initialized. Existing documents with the same `_id` are not overwritten. A missing default record is recreated on restart. The original in-memory catalog is removed; no fallback is used.

```powershell
docker compose -f compose.mongo.yml exec -T mongodb mongosh polyglotmesh --quiet --eval "db.products.find().sort({_id:1}).toArray()"
Invoke-RestMethod http://localhost:7071/api/data/products
```

The API exposes `_id` as `id`, preserving existing frontend and pricing contracts. Python and JavaScript retain `db.find('products')` / `db.find('orders')`. Standalone Java runs in its separate sandbox and does not receive database credentials or the guest proxy. No new CRUD or query-builder UI is introduced. H2 retains existing saved scripts, execution records and comparisons.

To stop the service without removing its data:

```powershell
docker compose -f compose.mongo.yml stop
```

Do not run `down -v` unless you intentionally want to delete the database volume. Keep this unauthenticated instance local; do not publish its port on the LAN or internet. The optional `MONGODB_URI` environment variable can configure a different authenticated MongoDB instance. Never commit credentials.

Backend tests require a running local MongoDB and use separate randomly named test databases. Set `POLYGLOTMESH_TEST_MONGODB_URI` to override the test server. Test cleanup drops only the generated test databases.
