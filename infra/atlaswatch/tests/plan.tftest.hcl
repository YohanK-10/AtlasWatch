# Runs without an AWS account: every AWS answer is made up.
mock_provider "aws" {
  mock_data "aws_availability_zones" {
    defaults = { names = ["eu-central-1a", "eu-central-1b"] }
  }
  mock_data "aws_ec2_instance_type_offerings" {
    defaults = { locations = ["eu-central-1b"] }
  }
  mock_data "aws_region" {
    defaults = { region = "eu-central-1" }
  }
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_resource "aws_instance" {
    defaults = { arn = "arn:aws:ec2:eu-central-1:123456789012:instance/i-0123456789abcdef0" }
  }
  mock_resource "aws_iam_openid_connect_provider" {
    defaults = { arn = "arn:aws:iam::123456789012:oidc-provider/token.actions.githubusercontent.com" }
  }
  mock_resource "aws_ssm_document" {
    defaults = { arn = "arn:aws:ssm:eu-central-1:123456789012:document/atlaswatch-deploy" }
  }
  mock_resource "aws_sns_topic" {
    defaults = { arn = "arn:aws:sns:eu-central-1:123456789012:atlaswatch-alerts" }
  }
}

variables {
  site_domain = "atlaswatch.example.com"
  alert_email = "test@example.com"
}

run "whole_setup" {
  assert {
    condition     = output.github_variables.AWS_DEPLOY_DOCUMENT == "atlaswatch-deploy" && output.settings_parameter == "/atlaswatch/env"
    error_message = "The names that the workflow and the server rely on changed."
  }
}

run "bad_domain_is_refused" {
  command = plan

  variables {
    site_domain = "https://atlaswatch.example.com/"
  }

  expect_failures = [var.site_domain]
}

run "server_is_closed_and_protected" {
  module {
    source = "../modules/docker-host"
  }

  variables {
    name           = "atlaswatch"
    repository_url = "https://example.com/app.git"
    instance_type  = "t3.small"
  }

  assert {
    condition     = toset([for r in aws_vpc_security_group_ingress_rule.web : r.from_port]) == toset([80, 443])
    error_message = "Only ports 80 and 443 may be reachable."
  }

  assert {
    condition     = aws_instance.this.metadata_options[0].http_tokens == "required" && aws_instance.this.metadata_options[0].http_put_response_hop_limit == 1
    error_message = "Containers must not be able to read the server's AWS permissions."
  }

  assert {
    condition     = aws_instance.this.root_block_device[0].encrypted
    error_message = "The disk must be encrypted."
  }

  assert {
    condition     = aws_instance.this.credit_specification[0].cpu_credits == "unlimited" && contains(keys(aws_cloudwatch_metric_alarm.this), "cpu-costs-extra")
    error_message = "A burst server needs full speed at the start, and an alarm for what that can cost."
  }

  assert {
    condition     = length(aws_cloudwatch_metric_alarm.this) <= 10
    error_message = "More than 10 alarms cost money."
  }
}

run "fixed_size_server_has_no_burst_settings" {
  module {
    source = "../modules/docker-host"
  }

  variables {
    name           = "relay"
    repository_url = "https://example.com/app.git"
    instance_type  = "c7i-flex.large"
  }

  assert {
    condition     = length(aws_instance.this.credit_specification) == 0 && !contains(keys(aws_cloudwatch_metric_alarm.this), "cpu-costs-extra")
    error_message = "CPU credits exist only on t servers."
  }
}

run "only_main_of_one_repository_may_deploy" {
  module {
    source = "../modules/github-deploy"
  }

  variables {
    name                 = "atlaswatch"
    github_repository    = "YohanK-10/AtlasWatch"
    github_repository_id = "1022651217"
    oidc_provider_arn    = "arn:aws:iam::123456789012:oidc-provider/token.actions.githubusercontent.com"
    instance_arn         = "arn:aws:ec2:eu-central-1:123456789012:instance/i-0123456789abcdef0"
    app_dir              = "/opt/atlaswatch"
  }

  assert {
    condition = jsondecode(aws_iam_role.deploy.assume_role_policy).Statement[0].Condition.StringEquals == {
      "token.actions.githubusercontent.com:aud"           = "sts.amazonaws.com"
      "token.actions.githubusercontent.com:sub"           = "repo:YohanK-10/AtlasWatch:environment:production"
      "token.actions.githubusercontent.com:repository_id" = "1022651217"
      "token.actions.githubusercontent.com:ref"           = "refs/heads/main"
    }
    error_message = "The deploy role trusts something other than main of this repository."
  }

  assert {
    condition     = jsondecode(aws_ssm_document.deploy.content).parameters.commit.allowedPattern == "^[0-9a-f]{40}$"
    error_message = "The release command must accept nothing but a commit id."
  }
}
