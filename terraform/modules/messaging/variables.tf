variable "project" {
  type = string
}

variable "bus_name" {
  description = "Nom du bus EventBridge (lu par order et payment)"
  type        = string
}

variable "queues" {
  description = "Préfixes des files : chaque entrée donne <nom>-queue et <nom>-dlq"
  type        = list(string)
}

variable "visibility_timeout" {
  description = "Durée (s) pendant laquelle un message lu reste invisible"
  type        = number
  default     = 30
}

variable "max_receive_count" {
  description = "Nombre d'échecs avant envoi en DLQ"
  type        = number
  default     = 3
}

variable "rules" {
  description = "Règles EventBridge : filtre (source + detail-type) et files cibles"
  type = map(object({
    source       = string
    detail_types = list(string)
    targets      = list(string)
  }))
}