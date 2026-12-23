def call(Map cfg = [:]) {
  def d = boutiqueDefaults()
  def cfgDir = cfg.configDir ?: 'config'
  sh "rm -rf ${cfgDir}"
  sshagent([d.configRepoCred]) {
    sh "git clone --branch ${d.configBranch} ${d.configRepo} ${cfgDir}"
  }
}
