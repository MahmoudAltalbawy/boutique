
// updateConfig(manifest: 'cart.yml', image: 'cartservice')
//
// Updates the desired image in the config repository
// and commits/pushes the change for GitOps reconciliation.

def call(Map cfg) {

    def d = boutiqueDefaults()
    def cfgDir = cfg.configDir ?: 'config'

    if (!cfg.manifest || !cfg.image) {
        error 'manifest and image are required'
    }

    if (!env.IMAGE || !env.TAG) {
        error 'IMAGE or TAG is missing'
    }

    // Checkout configuration repository
    sh "rm -rf ${cfgDir}"

    sshagent([d.configRepoCred]) {
        sh """
            git clone \
                --branch ${d.configBranch} \
                ${d.configRepo} \
                ${cfgDir}
        """
    }

    // Update desired image
    dir(cfgDir) {
        sh """
            sed -E -i 's|^( *image: ).*/${cfg.image}:.*|\\\\1${env.IMAGE}:${env.TAG}|' ${cfg.manifest}

            grep -q 'image: ${env.IMAGE}:${env.TAG}' ${cfg.manifest} || {
                echo 'Image line was not updated - check ${cfg.manifest}'
                exit 1
            }
        """
    }

    // Commit and push desired state
    recordVersion(
        manifest: cfg.manifest,
        image: cfg.image
    )
}

