// changedSince(path: 'services/cartservice', force: params.FORCE_BUILD)
// Returns true when that folder changed since the last successful build.
def call(Map cfg) {
  if (cfg.force) {
    echo 'FORCE_BUILD ticked - building'
    return true
  }
  def base = env.PREV_OK_COMMIT
  if (!base) {
    echo 'No previous successful build - building'
    return true
  }
  // exit code 0 = no differences, 1 = differences, anything else = error (treated as changed)
  def rc = sh(script: "git diff --quiet ${base} HEAD -- ${cfg.path}", returnStatus: true)
  if (rc == 0) {
    echo "No changes in ${cfg.path} since ${base.take(7)} - skipping"
    return false
  }
  echo "Changes found in ${cfg.path} since ${base.take(7)} - building"
  return true
}
