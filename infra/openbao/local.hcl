# Configuração de desenvolvimento. A porta é publicada apenas no loopback pelo Compose.
ui = true
disable_mlock = true
api_addr = "http://127.0.0.1:8200"
cluster_addr = "https://openbao:8201"

listener "tcp" {
  address = "0.0.0.0:8200"
  tls_disable = true
}

storage "raft" {
  path = "/openbao/file"
  node_id = "fiscal-audit-local"
}
