
// buildImage(image: 'cartservice', context: 'services/cartservice/src')
// Optional: noCache: true, pull: true
def call(Map cfg) {
    def d = boutiqueDefaults()
    env.IMAGE = "${d.dockerUser}/${cfg.image}"

    def flags = []
    if (cfg.pull) {
        flags << '--pull'
    }
    if (cfg.noCache) {
        flags << '--no-cache'
    }

    def buildFlags = flags.join(' ')

    sh "docker build ${buildFlags} -t ${env.IMAGE}:${env.TAG} ${cfg.context}"
}

