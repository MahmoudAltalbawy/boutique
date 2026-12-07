// checkoutCode() - pulls the code from GitHub, sets env.TAG (short commit SHA)
// and env.PREV_OK_COMMIT (commit of the last successful build, empty on the first build).
def call() {
  def scmVars = checkout scm
  env.TAG = scmVars.GIT_COMMIT.take(7)
  env.PREV_OK_COMMIT = scmVars.GIT_PREVIOUS_SUCCESSFUL_COMMIT ?: ''
  echo "Commit ${env.TAG}; last successful build was at ${env.PREV_OK_COMMIT ? env.PREV_OK_COMMIT.take(7) : 'none (first build)'}"
}
