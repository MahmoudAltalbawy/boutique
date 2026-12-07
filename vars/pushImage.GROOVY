// pushImage() - logs in with the Docker Hub credential and pushes env.IMAGE:env.TAG
def call() {
  def d = boutiqueDefaults()
  withCredentials([usernamePassword(credentialsId: d.dockerCred,
                                    usernameVariable: 'HUB_USER',
                                    passwordVariable: 'HUB_PASS')]) {
    sh '''
      echo "$HUB_PASS" | docker login -u "$HUB_USER" --password-stdin
      docker push "$IMAGE:$TAG"
      docker logout
    '''
  }
}
