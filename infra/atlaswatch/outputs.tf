output "public_ip" {
  description = "Point the domain's A record here."
  value       = module.server.public_ip
}

output "settings_parameter" {
  description = "Parameter Store name for the contents of deploy/.env."
  value       = module.server.settings_parameter
}

output "backup_bucket" {
  value = module.server.backup_bucket
}

output "github_variables" {
  description = "Repository variables that turn on automatic releases."
  value = {
    AWS_REGION          = var.region
    AWS_DEPLOY_ROLE_ARN = module.deploy.role_arn
    AWS_DEPLOY_DOCUMENT = module.deploy.document_name
    AWS_INSTANCE_ID     = module.server.instance_id
    SITE_DOMAIN         = var.site_domain
  }
}
