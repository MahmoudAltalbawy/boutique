// scanImage()  or  scanImage(severity: 'CRITICAL', ignoreUnfixed: true)
// Fails the build (exit code 1) when Trivy finds HIGH or CRITICAL issues.
def call(Map cfg = [:]) {
  def severity = cfg.severity ?: 'HIGH,CRITICAL'
  def extra = cfg.ignoreUnfixed ? '--ignore-unfixed' : ''
  sh "trivy image --no-progress --timeout 10m --exit-code 1 --severity ${severity} ${extra} ${env.IMAGE}:${env.TAG}"
}
