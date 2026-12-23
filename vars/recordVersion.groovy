def call(Map cfg) {
  def d = boutiqueDefaults()
  dir(cfg.configDir ?: 'config') {
    sshagent([d.configRepoCred]) {
      sh """
        git config user.name 'jenkins'
        git config user.email 'jenkins@boutique.local'
        git add ${d.valuesFile}
        if git diff --cached --quiet; then echo 'values already record this version'; exit 0; fi
        git commit -m '${cfg.image}: deploy ${env.TAG}'
        for i in 1 2 3; do
          git pull --rebase origin ${d.configBranch} && git push origin HEAD:${d.configBranch} && exit 0
          git rebase --abort || true
          sleep 3
        done
        echo 'could not push the version commit'
        exit 1
      """
    }
  }
}
