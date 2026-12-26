# Online Boutique: GitOps CI/CD on minikube with Jenkins and Argo CD

A CI/CD pipeline for four services of Google's
[Online Boutique](https://github.com/GoogleCloudPlatform/microservices-demo)
(frontend, productcatalogservice, currencyservice, cartservice) plus Redis.
Jenkins tests, analyses, builds, scans and pushes each changed service, then commits the new image tag
to the config repo. Argo CD deploys the Helm chart from that repo (sync is currently manual).

| | |
|---|---|
| Code repo | `github.com/mahmoudaltalbawy/boutique` (this repo) |
| Config repo | `github.com/mahmoudaltalbawy/boutique-config` (Helm chart and Argo CD Application) |
| Images | `hub.docker.com/u/mahmoudaltalbawy10` |
| Target | minikube (Docker driver, Calico CNI, ingress addon) |
| Deployment | Argo CD + Helm |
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
      jenkins[Jenkins container<br/>docker, trivy, sonar-scanner]
      sonar[SonarQube container]
      mk[minikube node: 4 CPU, 6 GB, Calico]
    end
  end
  gh[(GitHub: boutique and boutique-config)] --> jenkins
  jenkins --> sonar
  jenkins -->|push images| hub[(Docker Hub)]
  jenkins -->|commit image tag| gh
  subgraph cluster[inside minikube]
    argo[Argo CD]
  end
  argo -->|reads config repo| gh
  argo -->|sync| mk
  mk -->|pull images| hub
```

---

## 2. Repositories

Two repos keep application code separate from the desired cluster state:

```
boutique/                         (code repo, built by Jenkins)
├── services/                     source, Dockerfile and Jenkinsfile per service
├── vars/                         Jenkins shared library
└── README.md

boutique-config/                  (desired state, read by Argo CD)
├── argocd/                       Argo CD Application and UI ingress (applied by hand)
└── helm/boutique/
    ├── Chart.yaml
    ├── values.yaml               image repositories, tags, replica count
    └── templates/                Deployments, Services, Ingress, NetworkPolicies
```

Jenkins writes only the image tag to the config repo. Those commits never trigger a build, because only
the code repo does.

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
  p --> d[Commit new tag to values.yaml in boutique-config]
  d --> a[Argo CD: app is OutOfSync]
  a --> y[Manual sync: rolling update in minikube]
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
| Record version | updates the service's tag in `values.yaml`, commits and pushes | the update or push fails |

Deployment happens outside Jenkins: Argo CD applies the chart when the application is synced.

| Service | Test command | Test image |
|---|---|---|
| frontend, productcatalogservice | `go test ./...` | `golang:1.27-alpine` |
| currencyservice | `npm ci && npm test` | `node-test:24-alpine` |
| cartservice | `dotnet test` | `mcr.microsoft.com/dotnet/sdk:10.0` |

**Triggers.** Each job polls the code repo every 2 minutes. The "Detect change" stage stops unchanged
services early (`NOT_BUILT`).

**Rollback.** Revert the tag commit in `boutique-config`, then sync in Argo CD.

**Credentials** (all in Jenkins, none in Git): `docker-hub-cred`, `github-boutique-cred`,
`github-boutique-config-cred`, `sonar-cred`.

---

## 4. Kubernetes

- Namespace `boutique`, 2 replicas per application service by default (`replicaCount`); a Deployment and a Service for each of the four services and for Redis.
- **Probes:** gRPC probes on the three backends, `httpGet /_healthz` on the frontend, `tcpSocket` on Redis.
  Startup, readiness and liveness are all set.
- **Resources** (CPU requests/limits and memory requests/limits per container):

| Workload | CPU | Memory |
|---|---|---|
| frontend | 300m / 500m | 520Mi / 840Mi |
| catalog, currency | 200m / 400m | 320Mi / 640Mi |
| cart | 400m / 500m | 320Mi / 640Mi |
| redis | 140m / 250m | 800Mi / 1000Mi |

- **Security context:** `runAsNonRoot`, UID and GID `10001`, `allowPrivilegeEscalation: false`,
  all capabilities dropped, `readOnlyRootFilesystem: true` (Redis gets a writable `emptyDir` at `/data`).
- **Ingress:** `boutique.local` to `frontend-service:80` and `argocd.local` to `argocd-server:80` (nginx class).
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

### Secrets

No secret is stored in either repo. Tokens and keys live only in Jenkins credentials.

---

## 5. How to run everything

**Prerequisites:** Ubuntu with Docker, `kubectl`, `minikube`, Docker Compose, a Docker Hub account and token,
and two GitHub deploy keys (one read-only on the code repo, one with write access on the config repo).

```bash
# 1. host setting for SonarQube
sudo sysctl -w vm.max_map_count=524288

# 2. cluster
minikube start --driver=docker --cpus=4 --memory=6144 --cni=calico --addons=ingress

# 3. Argo CD
kubectl create namespace argocd
kubectl apply -n argocd --server-side -f https://raw.githubusercontent.com/argoproj/argo-cd/stable/manifests/install.yaml

# 4. application (from a clone of boutique-config)
kubectl apply -f argocd/boutique.yml
echo "$(minikube ip) boutique.local argocd.local" | sudo tee -a /etc/hosts

# 5. Argo CD over plain HTTP behind the ingress (local lab only)
kubectl -n argocd patch configmap argocd-cmd-params-cm --type merge -p '{"data":{"server.insecure":"true"}}'
kubectl -n argocd rollout restart deployment argocd-server
# applied once by hand: the UI is needed before the first sync
kubectl apply -f argocd/argo-ing.yml
```

Then open `http://argocd.local` and sync `boutique`.

Jenkins and SonarQube run with Docker Compose on the host (the Compose files are not in this repo).

**Jenkins setup:** install the plugins (Git, Pipeline, Credentials Binding, SSH Agent, SonarQube Scanner,
Docker Pipeline), add the four credentials above, add a SonarQube server named `sonarqube`
(`http://sonarqube:9000`) and a SonarQube webhook to `http://jenkins:8080/sonarqube-webhook/`, and register
the library `boutique-lib` (this repo, branch `main`). Create four *Pipeline script from SCM* jobs with Script Path
`services/<service>/Jenkinsfile`, run each once, then pushes start them.

### Demo: a one-line change reaches the shop

1. Edit one line in a frontend template, for example a heading in `services/frontend/templates/`.
2. `git commit` and `git push`.
3. Only the frontend job runs the full pipeline; the other three show grey.
4. `boutique-config` receives a new commit `frontend: deploy <sha>`.
5. Sync `boutique` in Argo CD, then reload `http://boutique.local` to see the change.
