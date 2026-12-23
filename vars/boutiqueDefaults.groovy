
def call() {
  return [
    dockerUser    : 'mahmoudaltalbawy10',
    configRepo    : 'git@github.com:mahmoudaltalbawy/boutique-config.git',   
    configBranch  : 'main',
    namespace     : 'boutique',
    sonarServer   : 'sonarqube',               
    dockerCred    : 'docker-hub-cred',
    configRepoCred: 'github-boutique-config-cred',
    valuesFile    : 'helm/boutique/values.yaml'
           
  ]
}
