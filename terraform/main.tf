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