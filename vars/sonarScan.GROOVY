// sonarScan(name: 'cartservice', dir: 'services/cartservice')
// Runs the analysis, then waits for the quality gate (needs the SonarQube -> Jenkins webhook).
def call(Map cfg) {
  def d = boutiqueDefaults()
  def server = cfg.server ?: d.sonarServer
  def exclusions = cfg.exclusions ?: '**/node_modules/**,**/bin/**,**/obj/**,**/genproto/**,**/*.pb.go,**/static/**'
  dir(cfg.dir) {
    withSonarQubeEnv(server) {
      sh """
        sonar-scanner \\
          -Dsonar.projectKey=boutique-${cfg.name} \\
          -Dsonar.projectName=boutique-${cfg.name} \\
          -Dsonar.sources=. \\
          -Dsonar.exclusions='${exclusions}' \\
          -Dsonar.host.url=\$SONAR_HOST_URL \\
          -Dsonar.token=\$SONAR_AUTH_TOKEN
      """
    }
  }
  timeout(time: cfg.gateTimeoutMin ?: 5, unit: 'MINUTES') {
    waitForQualityGate abortPipeline: true
  }
}
