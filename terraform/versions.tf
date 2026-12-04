terraform {
  required_version = ">= 1.6"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
  }
}

provider "aws" {
  region = var.aws_region

  # Ajoutés automatiquement à TOUTES les ressources :
  # permet de les retrouver dans la console et la facturation
  default_tags {
    tags = {
      Project   = var.project
      ManagedBy = "terraform"
    }
  }
}