// verifyRollout(deployment: 'cart', manifest: 'cart.yml')
// Waits for the rollout. If it fails or times out, the previous manifest (from the config
// repo, which still holds the old version) is applied again and the build fails.
def call(Map cfg) {
  def d = boutiqueDefaults()
  def ns = cfg.namespace ?: d.namespace
  def cfgDir = cfg.configDir ?: 'config'
  withKubeConfig(credentialsId: d.kubeCred) {
    def rc = sh(script: "kubectl -n ${ns} rollout status deployment/${cfg.deployment} --timeout=${cfg.timeout ?: '180s'}",
                returnStatus: true)
    if (rc != 0) {
      echo "Rollout of ${cfg.deployment} failed or timed out - restoring the previous manifest"
      dir(cfgDir) {
        sh "git checkout -- ${cfg.manifest}"
        sh "kubectl apply -f ${cfg.manifest}"
      }
      sh "kubectl -n ${ns} rollout status deployment/${cfg.deployment} --timeout=120s || true"
      error "Rollout of ${cfg.deployment} did not finish; reverted to the previous manifest"
    }
  }
}
