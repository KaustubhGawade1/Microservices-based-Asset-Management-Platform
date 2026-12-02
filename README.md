# Asset Management System - Backend Documentation

This project is a microservices-based Asset Management System featuring authentication, asset storage (public/private), and administrative controls.

## Services Overview

1.  **Auth Service** (`:8081`): Manages user registration, login (JWT), logout, and token refreshing.
2.  **Asset Service** (`:8085`): Handles file uploads, folder creation, and public/private asset retrieval.
3.  **Admin Service** (`:8089`): provides privileged access to manage all assets and user roles.

---

## 1. Auth Service Features
**Base URL:** `http://localhost:8081/api/auth`

### User Management
*   **Sign Up**: Register a new user.
    *   **Endpoint:** `POST /signup`
    *   **Body:** `{"username": "user1", "email": "user1@example.com", "password": "password1", "role": ["user"]}`
*   **Sign In**: Log in to receive Access and Refresh tokens.
    *   **Endpoint:** `POST /signin`
    *   **Body:** `{"username": "user1", "password": "password1"}`
*   **Sign Out**: Invalidate the current session (clears cookie).
    *   **Endpoint:** `POST /signout`
*   **Get Current User**: Retrieve details of the authenticated user.
    *   **Endpoint:** `GET /me` (or `/user`)
    *   **Header:** `Authorization: Bearer <token>`
*   **Refresh Token**: Get a new access token using a refresh token.
    *   **Endpoint:** `POST /refreshtoken`
    *   **Body:** `{"refreshToken": "..."}`

---

## 2. Asset Service Features
**Base URL:** `http://localhost:8085/api`

### Asset Operations
*   **Upload File**: Upload a file with visibility settings.
    *   **Endpoint:** `POST /upload`
    *   **Params:**
        *   `file`: (MultipartFile)
        *   `isPublic`: `true` or `false` (default: false)
        *   `parentId`: (Optional) ID of the folder to upload into.
    *   **Curl Example:**
        ```bash
        curl -X POST http://localhost:8085/api/upload \
          -H "Authorization: Bearer <token>" \
          -F "file=@/path/to/image.png" \
          -F "isPublic=true"
        ```
*   **Create Folder**: Create a logical folder to organize assets.
    *   **Endpoint:** `POST /folder`
    *   **Params:** `name`, `parentId` (optional)
*   **Get Public Assets**: Retrieve a list of all assets marked as public.
    *   **Endpoint:** `GET /public/asset`
*   **Search Assets**: Search for assets by name.
    *   **Endpoint:** `GET /search?query=filename`
*   **Delete Asset**: Delete a specific asset (Owner/Admin only).
    *   **Endpoint:** `DELETE /asset/{id}`
*   **Get Asset by ID**: Retrieve metadata for a specific asset.
    *   **Endpoint:** `GET /asset/{id}`

---

## 3. Admin Service Features
**Base URL:** `http://localhost:8089/api/admin`
**Requirement:** Authenticated user must have `ROLE_ADMIN`.

### Asset Management
*   **View All Assets**: List every asset in the system regardless of ownership.
    *   **Endpoint:** `GET /assets`
*   **Delete Asset**: Force delete any asset.
    *   **Endpoint:** `DELETE /assets/{id}`
*   **Toggle Visibility**: Change an asset's visibility status.
    *   **Endpoint:** `POST /assets/{id}/visibility`
    *   **Body:** `{"makePublic": true}`
*   **Search All**: Global search across all users' assets.
    *   **Endpoint:** `GET /assets/search?q=...`
*   **Filter by User**: View all assets belonging to a specific user.
    *   **Endpoint:** `GET /assets/user/{username}`

### User Management
*   **View User Roles**: See what roles a user has (USER, EDITOR, ADMIN).
    *   **Endpoint:** `GET /users/{username}/roles`
*   **Update User Roles**: Grant or revoke roles.
    *   **Endpoint:** `PUT /users/{username}/roles`
    *   **Body:** `{"roles": ["USER", "ADMIN"]}`

---

## Authentication Flow
1.  **Login**: User sends `username` + `password` to `/api/auth/signin`.
2.  **Token**: Server returns a JWT `accessToken` and a UUID `refreshToken`.
3.  **Access**: Client sends `Authorization: Bearer <accessToken>` in headers for requests to Asset and Admin services.
4.  **Backend Check**: Services validate the JWT via a shared secret or by verifying signature (depending on config).
5.  **Refresh**: When `accessToken` expires, client sends `refreshToken` to `/api/auth/refreshtoken` to get a new one without logging in again.

## Local Ollama, MCP, and Kubernetes

The local AI path is `frontend -> AI agent -> Ollama`, with the AI agent calling the internal MCP service for public asset search. Ollama models and uploaded assets use persistent volume claims in Kubernetes. MCP is intentionally not exposed through Ingress.

### Deploy to Minikube

Build the Java modules first, then build and import their images:

```bash
cd asset-service && mvn -DskipTests package
cd ../ai-agent-service && mvn -DskipTests package
cd ../mcp-service && mvn -DskipTests package
cd ..
docker build -f asset-service/Dockerfile.simple -t microservices/asset-service:v3 ./asset-service
docker build -f ai-agent-service/Dockerfile.simple -t microservices/ai-agent-service:v2 ./ai-agent-service
docker build -f mcp-service/Dockerfile.simple -t microservices/mcp-service:v2 ./mcp-service
minikube image load microservices/asset-service:v3
minikube image load microservices/ai-agent-service:v2
minikube image load microservices/mcp-service:v2
minikube addons enable ingress
kubectl apply -f k8s/
kubectl get pods,pvc,ingress
```

The Ollama model loader downloads `llama3.2:3b` on first deployment; this requires registry access and several gigabytes of free disk space. CPU-only inference can be slow, especially during the first model load. The Ollama model volume keeps the download across pod restarts.

### Frontend configuration

Copy `asset-manager/frontend-app/.env.example` to `.env.local` before building the frontend. The browser must use the Minikube IP, not Kubernetes service DNS names. Find the IP with `minikube ip`. Rebuild/restart Vite after changing these values.

### Verify

```bash
kubectl rollout status deployment/ollama
kubectl rollout status deployment/mcp-service
kubectl rollout status deployment/ai-agent-service
kubectl port-forward service/ai-agent-service 18091:8091
curl http://localhost:18091/actuator/health
```

MCP tools currently expose only public asset search/list operations. Private asset tools require forwarding and validating the signed-in user's authorization before adding them.

### Current data and security status

At the time of this setup, the `asset_db.asset` table and the mounted `/data/uploads` directory are both empty. MCP search therefore correctly returns an empty list (`[]`). The AI endpoint should still return a normal answer explaining that there are no matching public assets; a closed connection or `curl: (52) Empty reply from server` is a transport/runtime failure, not the expected response to an empty result. Minikube reported intermittent `NodeNotReady` events during the slow inference attempts.

Authentication is not yet implemented for the AI or MCP services. The AI route is reachable through the local Ingress without a JWT, so anyone who can reach that Ingress can submit prompts and consume local model resources. MCP is a ClusterIP service and is not exposed through Ingress, but it has no service-level authentication; other pods in the cluster or a user with cluster access can call it. Its current tool allowlist only reads public asset metadata through `/api/public/asset`; it does not read private asset metadata or file contents. Do not expose this setup publicly as-is.

Before public deployment, require and validate the user's JWT at the AI endpoint, propagate verified identity to MCP, authorize every tool call against that user's ownership/visibility, and restrict MCP network access to the AI service (for example with Kubernetes NetworkPolicies and service credentials). Keep public-asset operations explicitly separate from owner-scoped private-asset operations.

### Improving local response time later

The current Minikube node runs Ollama on CPU. On this laptop, the first 3B chat call took about 3 minutes 10 seconds for a short prompt; the next call took about 1 minute. Ollama logs showed roughly 0.3-1 generated tokens per second. This is slow but expected for a 3B model running inside a resource-limited local Kubernetes VM. Keep `llama3.2:3b` as the default when response quality matters more than latency.

Tune one item at a time and compare the same prompt with `time curl .../api/ai/chat`:

1. **Give Minikube more host resources**: check available capacity with `free -h` and `nproc`, then start it with appropriate values, for example `minikube stop && minikube start --cpus=4 --memory=8192`. Do not allocate all host RAM/CPU to the VM.
2. **Use a GPU-backed Ollama host**: if supported, run Ollama natively with GPU drivers or on a machine with a supported NVIDIA/AMD GPU. Point `OLLAMA_BASE_URL` at that private host/service.
3. **Choose a smaller or quantized model**: set `OLLAMA_MODEL` consistently in the AI service and model-loader configuration. Smaller models respond faster but may be less capable; pull and evaluate a replacement before changing the default.
4. **Avoid cold model loads**: `OLLAMA_KEEP_ALIVE=30m` is configured so Ollama retains the loaded model after requests. The first call after a pod restart still has to load the model.
5. **Reduce serial model work**: the current AI flow asks the model to select a tool and then asks again to produce the answer. A future native Ollama tool-calling integration can reduce prompt overhead and avoid unnecessary calls when no asset tool is needed.
6. **Keep prompts and responses short**: large asset lists, long conversation history, and long generated answers increase CPU time. Add pagination and cap result counts before passing data to the model.

The Ingress read/send timeout is set to 300 seconds for local inference. Increasing it only prevents proxy timeouts; it does not make model generation faster. Measure Ollama request timing in `kubectl logs deployment/ollama` and check `kubectl get pods` for restarts before increasing timeouts further.
