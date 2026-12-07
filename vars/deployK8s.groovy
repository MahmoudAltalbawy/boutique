// deployK8s(manifest: 'cart.yml', image: 'cartservice')
// Clones the config repo, points the manifest at the new image tag, applies it.
// The change is NOT committed here: it is committed only after the rollout succeeds.
def call(Map cfg) {
  def d = boutiqueDefaults()
  def cfgDir = cfg.configDir ?: 'config'
  sh "rm -rf ${cfgDir}"
  sshagent([d.configRepoCred]) {
    sh "git clone --branch ${d.configBranch} ${d.configRepo} ${cfgDir}"
  }
  dir(cfgDir) {
    sh """
      sed -E -i 's|^( *image: ).*/${cfg.image}:.*|\\1${env.IMAGE}:${env.TAG}|' ${cfg.manifest}
      grep -q 'image: ${env.IMAGE}:${env.TAG}' ${cfg.manifest} || { echo 'image line was not updated - check ${cfg.manifest}'; exit 1; }
    """
    withKubeConfig(credentialsId: d.kubeCred) {
      sh "kubectl apply -f ${cfg.manifest}"
    }
  }
}
