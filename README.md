
# Project Title

A brief description of what this project does and who it's for

# Online Boutique: CI/CD from `git push` to a running Pod on minikube

A hands-off CI/CD pipeline for four services of Google's
[Online Boutique](https://github.com/GoogleCloudPlatform/microservices-demo)
(frontend, productcatalogservice, currencyservice, cartservice) plus Redis.
A commit on GitHub is tested, analysed, built, scanned, pushed and rolled out to minikube
with no manual step, and a failed rollout is reverted automatically.

| | |
|---|---|
| Code repo | `github.com/mahmoudaltalbawy/boutique` (this repo) |
| Config repo | `github.com/mahmoudaltalbawy/boutique-config` (Kubernetes manifests) |
| Images | `hub.docker.com/u/mahmoudaltalbawy10` |
| Target | minikube (Docker driver, Calico CNI, ingress addon) |
| CI tools | Jenkins, SonarQube, Trivy (Docker Compose on an Ubuntu host) |

---

## 1. Architecture

```mermaid
flowchart LR
  user([Browser]) -->|http://boutique.local| ing[Ingress nginx]
  subgraph ns[namespace boutique]
    ing -->|80| fes[frontend-service]
    fes --> fe[frontend :8080]
    fe -->|gRPC 3550| cats[catalog-service] --> cat[catalog]
    fe -->|gRPC 7000| curs[currency-service] --> cur[currency]
    fe -->|gRPC 7070| carts[cart-service] --> cart[cart]
    cart -->|TCP 6379| reds[redis-service] --> redis[(redis)]
    fe -.->|not deployed| oos[recommendation / shipping / checkout / ad]
  end
```

| Service | Language | Port | Calls |
|---|---|---|---|
| frontend | Go | 8080 | catalog, currency, cart |
| productcatalogservice | Go | 3550 | none (reads `products.json`) |
| currencyservice | Node.js | 7000 | none |
| cartservice | C# (.NET) | 7070 | redis-service:6379 |
| redis | Redis | 6379 | none |

**Out of scope (per the brief):** recommendation, shipping, checkout, ad and the shopping
assistant are not deployed. The frontend still requires all eight service addresses at
startup (it panics if one is unset), so the five missing ones are set to placeholder names in
`frontend-config.yml`. Pages that need them (the cart page's shipping quote, checkout) show
errors by design. Browsing, currency switching and adding to the cart work.

### Naming convention

| Object | Pattern | Example |
|---|---|---|
| Deployment, container, pod label `service:` | plain name | `cart` |
| Service (the DNS name other pods use) | `<name>-service` | `cart-service` |
| Docker Hub repository | original service name | `mahmoudaltalbawy10/cartservice` |

Labels, not names, connect a Service to its pods and a NetworkPolicy to its workload.

### Environment

```mermaid
flowchart TB
  subgraph host[Ubuntu host: 16 GB RAM, 4 cores / 8 threads]
    subgraph docker[Docker Engine]
      jenkins[Jenkins container<br/>docker, kubectl, trivy, sonar-scanner]
      sonar[SonarQube container]
      mk[minikube node: 4 CPU, 6 GB, Calico]
    end
  end
  gh[(GitHub: boutique and boutique-config)] --> jenkins
  jenkins --> sonar
  jenkins -->|push images| hub[(Docker Hub)]
  jenkins -->|kubectl, minikube network| mk
  mk -->|pull images| hub
```

---

## 2. Repositories

Two private repos, so that code and desired cluster state are separated:

```
boutique/                         (code repo, built by Jenkins)
├── services/
│   ├── frontend/                 source + Dockerfile + Jenkinsfile
│   ├── productcatalogservice/
│   ├── currencyservice/
│   └── cartservice/              Dockerfile in src/, tests in tests/
├── vars/                         Jenkins shared library (one step per stage)
└── README.md

boutique-config/                  (desired state, updated by the pipeline)
├── cart.yml  catalog.yml  currency.yml  frontend.yml  redis.yml
├── *-service.yml  frontend-config.yml  ingress.yml
├── *-networkpolicy.yml  default-deny.yml
└── bootstrap/                    ServiceAccount, Role, RoleBinding (applied by hand only)
```

Why two repos: the pipeline writes a "deployed version" commit to the config repo after every
successful rollout, so Git always describes what is running. Only the code repo triggers builds,
so those commits never start a build loop and gives a good stream of tags and lowering the rate of robotic commits

---

## 3. Pipeline

One Jenkinsfile per service. Each is a small declarative pipeline that holds only that service's
values (paths, image name, test command) and calls steps from the shared library in `vars/`.

```mermaid
flowchart TD
  push[git push to boutique] --> trig[Jenkins: Poll SCM or GitHub webhook]
  trig --> co[Checkout + short SHA tag]
  co --> det{Detect change:<br/>did services/NAME change?}
  det -->|no| skip[NOT_BUILT: build skipped]
  det -->|yes| t[Test: go test / npm test / dotnet test]
  t --> s[SonarQube analysis + quality gate]
  s --> b[Build image NAME:SHA]
  b --> sc[Trivy scan: fail on HIGH or CRITICAL]
  sc --> p[Push image to Docker Hub]
  p --> d[Deploy: set new tag in config repo clone, kubectl apply]
  d --> v{Verify: rollout status, 180 s}
  v -->|ready| r[Record version: commit and push to boutique-config]
  v -->|failed or timeout| rb[Restore previous manifest, kubectl apply, fail the build]
```

| Stage | What it does | Fails the build when |
|---|---|---|
| Checkout | pulls the code from GitHub, sets the tag to the short commit SHA | the checkout fails |
| Detect change | `git diff` of `services/<name>` since the last successful build | (skips the run when nothing changed) |
| Test | the service's own tests in a throw-away container | a test fails |
| SonarQube | scanner analysis, then waits for the quality gate | the gate fails or times out |
| Build image | `docker build`, tag = short SHA (never `latest`) | the build fails |
| Scan image | `trivy image --severity HIGH,CRITICAL --exit-code 1` | HIGH or CRITICAL findings |
| Push image | login with a Jenkins credential, `docker push` | the push fails |
| Deploy | edits the `image:` line in the config repo clone and runs `kubectl apply` | apply fails |
| Verify | `kubectl rollout status --timeout=180s`; on failure re-applies the previous manifest | the rollout does not finish |
| Record version | commits the new tag to `boutique-config` (only after a successful rollout) | the push fails |

| Service | Test command | Test image |
|---|---|---|
| frontend, productcatalogservice | `go test ./...` | `golang:1.27-alpine` |
| currencyservice | `npm ci && npm test` | `node-test:24-alpine` |
| cartservice | `dotnet test` | `mcr.microsoft.com/dotnet/sdk:10.0` |

**Triggers.** Poll SCM runs every 1 minute. A push with an Additional Behaviour that forbid the other jobs from running, and a
"Detect change" stage makes unchanged services stop in seconds (grey, `NOT_BUILT`), so only the changed
service goes through the full pipeline. 

**Rollback.** The new manifest is applied but not committed. If the rollout fails or times out, the manifest
from Git (the previous version) is applied again and the build fails. The config repo therefore never
contains a version that did not roll out.

**Credentials** (all in Jenkins, none in Git): `docker-hub-cred`, `github-boutique-cred`,
`github-boutique-config-cred`, `sonar-cred`, `kubeconfig-jenkins`.

---

## 4. Kubernetes

- Namespace `boutique`; a Deployment and a Service for each of the four services and for Redis.
- **Probes:** gRPC probes on the three backends, `httpGet /_healthz` on the frontend, `tcpSocket` on Redis.
  Startup, readiness and liveness are all set.
- **Resources** (CPU requests/limits and memory requests/limits per container):

| Workload | CPU | Memory |
|---|---|---|
| frontend, catalog, currency | 200m / 400m | 320Mi / 640Mi |
| cart | 400m / 500m | 320Mi / 640Mi |
| redis | 140m / 250m | 800Mi / 1000Mi |

- **Security context:** `runAsNonRoot`, UID and GID `10001`, `allowPrivilegeEscalation: false`,
  all capabilities dropped, `readOnlyRootFilesystem: true` (Redis gets a writable `emptyDir` at `/data`).
- **Ingress:** `boutique.local` to `frontend-service:80` (nginx class).
- **Configuration:** the frontend's service addresses are in the ConfigMap `frontend-config`.
- **Storage:** none persistent. Redis holds only shopping carts, as ephemeral session data (`emptyDir`).

### NetworkPolicies (needs Calico)

A default-deny policy blocks all ingress and egress in the namespace, then one policy per workload
opens only what is needed:

| Workload | Ingress from | Egress to |
|---|---|---|
| frontend | ingress-nginx namespace (8080) | catalog 3550, currency 7000, cart 7070, DNS |
| catalog | frontend (3550) | none |
| currency | frontend (7000) | none |
| cart | frontend (7070) | redis 6379, DNS |
| redis | cart (6379) | none |

### Least-privilege deployer (hardening)

`bootstrap/` holds a ServiceAccount `jenkins` and a Role `pipe-servant`. The role can only manage
Deployments and read ReplicaSets and Pods in `boutique`. Jenkins deploys with a kubeconfig built from this
account's token instead of the cluster-admin certificate. Those files are applied by hand and never by a pipeline.

### Secrets

No secret is stored in either repo. Tokens, keys and the kubeconfig live only in Jenkins credentials.

---

## 5. How to run everything

**Prerequisites:** Ubuntu with Docker, `kubectl`, `minikube`, Docker Compose, a Docker Hub account and token,
and two GitHub deploy keys (one read-only on the code repo, one with write access on the config repo).

```bash
# 1. host settings for SonarQube
sudo sysctl -w vm.max_map_count=524288

# 2. cluster
minikube start --driver=docker --cpus=4 --memory=6144 --cni=calico --addons=ingress
kubectl create namespace boutique

# 3. application (from a clone of boutique-config; file names as in the repo)
kubectl apply -f redis.yml -f redis-service.yml
kubectl apply -f cart.yml -f cart-service.yml -f catalog.yml -f catalog-service.yml \
              -f currency.yml -f currency-service.yml
kubectl apply -f frontend-config.yml -f frontend.yml -f frontend-service.yml -f ingress.yml
echo "$(minikube ip) boutique.local" | sudo tee -a /etc/hosts
kubectl apply -f cart-networkpolicy.yml -f frontend-networkpolicy.yml -f catalog-networkpolicy.yml \
              -f currency-networkpolicy.yml -f redis-networkpolicy.yml
kubectl apply -f default-deny.yml
kubectl apply -f bootstrap/                  # optional: deployer ServiceAccount and Role

# 4. CI tools: Jenkins (docker, kubectl, trivy, sonar-scanner) and SonarQube
echo "DOCKER_GID=$(getent group docker | cut -d: -f3)" > .env
docker compose up -d --build                 # Jenkins on :8080, SonarQube on :9000
```

**Jenkins setup:** install the plugins (Git, Pipeline, Credentials Binding, SSH Agent, SonarQube Scanner,
Docker Pipeline, Kubernetes CLI), add the five credentials above, add a SonarQube server named `sonarqube`
(`http://sonarqube:9000`) and a SonarQube webhook to `http://jenkins:8080/sonarqube-webhook/`, and register
the library `boutique-lib` (this repo, branch `main`). Create four *Pipeline script from SCM* jobs with Script Path
`services/<service>/Jenkinsfile`, run each once, then pushes start them.

### Demo: a one-line change reaches the shop

1. Edit one line in a frontend template, for example a heading in `services/frontend/templates/`.
2. `git commit` and `git push`.
3. Only the frontend job runs the full pipeline; the other three show grey.
4. `boutique-config` rec    eives a new commit `frontend: deploy <sha>`.
5. Reload `http://boutique.local`: the change is live, with no manual Jenkins or kubectl step.

---

## 6. Proof

| Evidence | Screenshot |
|---|---|
| frontend pipeline green | `docs/screenshots/01-pipeline-frontend.png` |
| productcatalogservice pipeline green | `docs/screenshots/02-pipeline-productcatalog.png` |
| currencyservice pipeline green | `docs/screenshots/03-pipeline-currency.png` |
| cartservice pipeline green | `docs/screenshots/04-pipeline-cart.png` |
| SonarQube dashboard | `docs/screenshots/05-sonarqube.png` |
| `kubectl get pods -n boutique` | `docs/screenshots/06-pods.png` |
| shop in the browser at `boutique.local` | `docs/screenshots/07-shop.png` |
| unchanged services skipped (grey) | `docs/screenshots/08-skipped-builds.png` |
| NetworkPolicy blocks an unlabelled pod | `docs/screenshots/09-networkpolicy.png` |
| failed rollout reverted (optional) | `docs/screenshots/10-rollback.png` |

![frontend pipeline](docs/screenshots/01-pipeline-frontend.png)
![shop](docs/screenshots/07-shop.png)

---
