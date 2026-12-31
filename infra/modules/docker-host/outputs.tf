output "instance_id" {
  value = aws_instance.this.id
}

output "instance_arn" {
  value = aws_instance.this.arn
}

output "public_ip" {
  value = aws_eip.this.public_ip
}

output "app_dir" {
  value = local.app_dir
}

output "settings_parameter" {
  value = local.settings_parameter
}

output "backup_bucket" {
  value = aws_s3_bucket.backups.bucket
}
