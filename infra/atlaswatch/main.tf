terraform {
  required_version = ">= 1.10"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
  }
}

provider "aws" {
  region = var.region

  default_tags {
    tags = { Project = "atlaswatch", ManagedBy = "terraform" }
  }
}

module "server" {
  source = "../modules/docker-host"

  name           = "atlaswatch"
  repository_url = "https://github.com/YohanK-10/AtlasWatch.git"
  site_domain    = var.site_domain
  instance_type  = var.instance_type
  alert_email    = var.alert_email
}

resource "aws_iam_openid_connect_provider" "github" {
  url            = "https://token.actions.githubusercontent.com"
  client_id_list = ["sts.amazonaws.com"]
}

module "deploy" {
  source = "../modules/github-deploy"

  name                 = "atlaswatch"
  github_repository    = "YohanK-10/AtlasWatch"
  github_repository_id = "1022651217"
  oidc_provider_arn    = aws_iam_openid_connect_provider.github.arn
  instance_arn         = module.server.instance_arn
  app_dir              = module.server.app_dir
}

# Counts spending before credits, so it warns while credits are still paying.
resource "aws_budgets_budget" "monthly" {
  name         = "atlaswatch-monthly"
  budget_type  = "COST"
  limit_amount = tostring(var.monthly_budget_usd)
  limit_unit   = "USD"
  time_unit    = "MONTHLY"

  cost_types {
    include_credit = false
    include_refund = false
  }

  dynamic "notification" {
    for_each = [50, 80, 100]
    content {
      comparison_operator        = "GREATER_THAN"
      threshold                  = notification.value
      threshold_type             = "PERCENTAGE"
      notification_type          = "ACTUAL"
      subscriber_email_addresses = [var.alert_email]
    }
  }
}
