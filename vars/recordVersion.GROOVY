// recordVersion(manifest: 'cart.yml', image: 'cartservice')
// After a successful rollout, commits the new image tag to the config repo,
// so Git always describes what is really running.
def call(Map cfg) {
  def d = boutiqueDefaults()
  dir(cfg.configDir ?: 'config') {
    sshagent([d.configRepoCred]) {
      sh """
        git config user.name 'jenkins'
        git config user.email 'jenkins@boutique.local'
        git add ${cfg.manifest}
        if git diff --cached --quiet; then echo 'manifest already records this version'; exit 0; fi
        git commit -m '${cfg.image}: deploy ${env.TAG}'
        for i in 1 2 3; do
          git pull --rebase origin ${d.configBranch} && git push origin HEAD:${d.configBranch} && exit 0
          sleep 3
        done
        echo 'could not push the version commit'
        exit 1
      """
    }
  }
}
