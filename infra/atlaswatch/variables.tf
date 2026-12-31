variable "region" {
  description = "AWS region. eu-north-1 (Stockholm) is about 9% cheaper than Frankfurt."
  type        = string
  default     = "eu-central-1"
}

variable "site_domain" {
  description = "Hostname visitors use, such as atlaswatch.example.com."
  type        = string

  validation {
    condition     = can(regex("^[a-z0-9.-]+\\.[a-z]{2,}$", var.site_domain))
    error_message = "Give only the hostname, without https:// or a path."
  }
}

variable "alert_email" {
  description = "Where alarms and cost warnings go."
  type        = string
  sensitive   = true
}

variable "instance_type" {
  description = "Server type."
  type        = string
  default     = "t3.small"
}

variable "monthly_budget_usd" {
  description = "Cost warnings are sent at 50, 80 and 100% of this."
  type        = number
  default     = 30
}
