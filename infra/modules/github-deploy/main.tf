# Lets one GitHub repository release one app to one server. GitHub proves who
# it is with a short-lived token, so no AWS key is stored in GitHub.
locals {
  claims = "token.actions.githubusercontent.com"
}

resource "aws_iam_role" "deploy" {
  name                 = "${var.name}-github-deploy"
  max_session_duration = 3600

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRoleWithWebIdentity"
      Principal = { Federated = var.oidc_provider_arn }
      Condition = {
        StringEquals = {
          "${local.claims}:aud"           = "sts.amazonaws.com"
          "${local.claims}:sub"           = "repo:${coalesce(var.github_subject, var.github_repository)}:environment:${var.github_environment}"
          "${local.claims}:repository_id" = var.github_repository_id
          "${local.claims}:ref"           = "refs/heads/main"
        }
      }
    }]
  })
}

# The only command GitHub may run. Its single input must be a commit id, so
# someone who gets into the workflow still can't run commands of their own.
resource "aws_ssm_document" "deploy" {
  name            = "${var.name}-deploy"
  document_type   = "Command"
  document_format = "JSON"

  content = jsonencode({
    schemaVersion = "2.2"
    description   = "Release one commit of ${var.name}"
    parameters = {
      commit = {
        type           = "String"
        description    = "Full commit id"
        allowedPattern = "^[0-9a-f]{40}$"
      }
    }
    mainSteps = [{
      action = "aws:runShellScript"
      name   = "release"
      inputs = {
        timeoutSeconds = "900"
        runCommand = [
          "set -eu",
          "export HOME=/root",
          "/usr/local/bin/app-settings",
          "${var.app_dir}/deploy/release.sh {{ commit }}",
        ]
      }
    }]
  })
}

resource "aws_iam_role_policy" "deploy" {
  name = "release"
  role = aws_iam_role.deploy.id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid      = "StartRelease"
        Effect   = "Allow"
        Action   = "ssm:SendCommand"
        Resource = [aws_ssm_document.deploy.arn, var.instance_arn]
      },
      {
        # AWS can't limit this one to a single command.
        Sid      = "ReadResult"
        Effect   = "Allow"
        Action   = "ssm:GetCommandInvocation"
        Resource = "*"
      },
    ]
  })
}
