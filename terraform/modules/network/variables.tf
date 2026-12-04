variable "project" {
  type = string
}

variable "vpc_cidr" {
  description = "Plage d'adresses du VPC"
  type        = string
}

variable "public_subnets" {
  description = "Sous-réseaux publics : une clé par AZ"
  type = map(object({
    cidr = string
    az   = string
  }))
}

variable "service_port_from" {
  description = "Premier port des microservices"
  type        = number
}

variable "service_port_to" {
  description = "Dernier port des microservices"
  type        = number
}