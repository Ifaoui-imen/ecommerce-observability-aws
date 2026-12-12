module "network" {
  source = "./modules/network"

  project  = var.project
  vpc_cidr = "10.0.0.0/16"

  public_subnets = {
    a = { cidr = "10.0.1.0/24", az = "us-east-1a" }
    b = { cidr = "10.0.2.0/24", az = "us-east-1b" }
  }

  service_port_from = 8080
  service_port_to   = 8099
}

module "messaging" {
  source = "./modules/messaging"

  project  = var.project
  bus_name = "ecommerce-bus"
  queues   = ["order", "payment", "inventory", "notification", "cart"]

  rules = {
    "order-created-rule" = {
      source       = "ecommerce.order"
      detail_types = ["OrderCreated"]
      targets      = ["payment", "inventory", "notification", "cart"]
    }
    "payment-result-rule" = {
      source       = "ecommerce.payment"
      detail_types = ["PaymentCompleted", "PaymentFailed"]
      targets      = ["order", "inventory", "notification"]
    }
  }
}

module "data" {
  source = "./modules/data"

  project     = var.project
  subnet_ids  = module.network.public_subnet_ids
  rds_sg_id   = module.network.security_group_ids["rds"]
  db_password = var.db_password
}