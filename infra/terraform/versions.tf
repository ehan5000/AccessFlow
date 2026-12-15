terraform {
  required_version = ">= 1.9"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
    random = {
      source  = "hashicorp/random"
      version = "~> 3.6"
    }
  }

  # Keep state remote and locked once more than one person applies. Example:
  # backend "s3" {
  #   bucket       = "my-terraform-state"
  #   key          = "accessflow/terraform.tfstate"
  #   region       = "us-east-1"
  #   use_lockfile = true
  #   encrypt      = true
  # }
}

provider "aws" {
  region = var.aws_region

  default_tags {
    tags = {
      Project     = "AccessFlow"
      Environment = var.environment
      ManagedBy   = "Terraform"
    }
  }
}
