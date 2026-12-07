// buildImage(image: 'cartservice', context: 'services/cartservice/src')
// Builds <dockerUser>/<image>:<short sha>. Never tags "latest".
def call(Map cfg) {
  def d = boutiqueDefaults()
  env.IMAGE = "${d.dockerUser}/${cfg.image}"
  sh "docker build -t ${env.IMAGE}:${env.TAG} ${cfg.context}"
}
