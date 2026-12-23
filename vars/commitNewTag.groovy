def call(Map cfg) {
  checkoutConfig()
  updateImageTag(key: cfg.key)
  recordVersion(image: cfg.image)
}
