output "role_arn" {
  value = aws_iam_role.deploy.arn
}

output "document_name" {
  value = aws_ssm_document.deploy.name
}
