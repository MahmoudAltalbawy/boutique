def call(Map cfg) {
  def d = boutiqueDefaults()
  if (!cfg.key || !env.TAG) { error 'key and TAG are required' }
  dir(cfg.configDir ?: 'config') {
    sh """
      sed -E -i '/^${cfg.key}:/,/^[^ #]/ s|^( *tag: ).*|\\1"${env.TAG}"|' ${d.valuesFile}
      sed -n '/^${cfg.key}:/,/^[^ #]/p' ${d.valuesFile} | grep -qF 'tag: "${env.TAG}"' || {
        echo 'Tag was not updated - check ${d.valuesFile}'
        exit 1
      }
    """
  }
}
