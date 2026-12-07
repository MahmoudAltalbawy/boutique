// unitTest(image: 'golang:1.27-alpine', dir: 'services/frontend', cmd: 'go test ./...', args: '-e X=1')
// Runs the service's own tests in a throw-away container. A failing test fails the build.
def call(Map cfg) {
  if (!cfg.image || !cfg.cmd) {
    error 'unitTest: image and cmd are required'
  }
  docker.image(cfg.image).inside("-e HOME=/tmp ${cfg.args ?: ''}") {
    dir(cfg.dir ?: '.') {
      sh cfg.cmd
    }
  }
}
