variable "name" {
  description = "Short name of the app. Used in resource names, tags and the settings parameter."
  type        = string

  validation {
    condition     = can(regex("^[a-z][a-z0-9-]{1,30}$", var.name))
    error_message = "Use lowercase letters, digits and hyphens, starting with a letter."
  }
}

variable "repository_url" {
  description = "Public Git address the server clones the app from."
  type        = string
}

variable "site_domain" {
  description = "Hostname visitors use, without https://."
  type        = string
}

variable "health_path" {
  description = "Path that answers 200 when the app works."
  type        = string
  default     = "/api/health"
}

variable "instance_type" {
  description = "EC2 server type."
  type        = string
}

variable "disk_gb" {
  description = "Size of the server's disk."
  type        = number
  default     = 30
}

variable "alert_email" {
  description = "Where alarms are sent. AWS emails a confirmation link first."
  type        = string
  sensitive   = true
}

variable "backup_days" {
  description = "How long database copies are kept in S3."
  type        = number
  default     = 30
}
