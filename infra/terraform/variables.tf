variable "aws_region" {
  description = "AWS region to deploy into."
  type        = string
  default     = "us-east-1"
}

variable "environment" {
  description = "Environment name, used in resource names and tags."
  type        = string
  default     = "demo"
}

variable "vpc_cidr" {
  description = "CIDR block for the VPC."
  type        = string
  default     = "10.40.0.0/16"
}

variable "certificate_arn" {
  description = "ACM certificate for HTTPS on the load balancer. Without one the site is served over plain HTTP and the refresh cookie cannot be marked Secure, which is acceptable only for a short-lived demo."
  type        = string
  default     = null
}

variable "image_tag" {
  description = "Image tag (the Git commit SHA) for the first deployment. Later deployments come from CI, which registers new task definition revisions."
  type        = string
}

variable "backend_cpu" {
  description = "Fargate CPU units for the API task."
  type        = number
  default     = 512
}

variable "backend_memory" {
  description = "Fargate memory (MiB) for the API task."
  type        = number
  default     = 1024
}

variable "backend_min_count" {
  description = "Minimum number of API tasks."
  type        = number
  default     = 1
}

variable "backend_max_count" {
  description = "Maximum number of API tasks for CPU-based autoscaling."
  type        = number
  default     = 3
}

variable "db_instance_class" {
  description = "RDS instance class."
  type        = string
  default     = "db.t4g.micro"
}

variable "db_allocated_storage" {
  description = "Initial RDS storage in GiB (autoscales up to four times this)."
  type        = number
  default     = 20
}

variable "db_multi_az" {
  description = "Run RDS in Multi-AZ mode. Recommended for production, off by default to keep a demo cheap."
  type        = bool
  default     = false
}

variable "db_deletion_protection" {
  description = "Protect the database from deletion."
  type        = bool
  default     = true
}

variable "seed_demo_data" {
  description = "Seed synthetic demo users and data on first start (only when the database is empty)."
  type        = bool
  default     = true
}

variable "log_retention_days" {
  description = "CloudWatch Logs retention."
  type        = number
  default     = 30
}

variable "alarm_email" {
  description = "Optional email address subscribed to CloudWatch alarm notifications."
  type        = string
  default     = null
}

variable "github_repository" {
  description = "GitHub repository (owner/name) allowed to deploy through OIDC. Leave null to skip the deploy role."
  type        = string
  default     = null
}

variable "create_github_oidc_provider" {
  description = "Create the GitHub Actions OIDC provider. Set false if the account already has one."
  type        = bool
  default     = true
}
