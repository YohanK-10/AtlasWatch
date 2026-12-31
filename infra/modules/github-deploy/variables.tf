variable "name" {
  description = "Short name of the app."
  type        = string
}

variable "github_repository" {
  description = "Repository allowed to deploy, as owner/name."
  type        = string
}

variable "github_repository_id" {
  description = "The repository's number on GitHub. Unlike its name, it can't be taken over by someone else."
  type        = string
}

variable "github_subject" {
  description = "How GitHub names the repository when it signs in. Repositories created after 15 July 2026 include id numbers: owner@owner-id/name@repository-id. Older ones use owner/name, the default."
  type        = string
  default     = null
}

variable "github_environment" {
  description = "GitHub environment the deploy job runs in."
  type        = string
  default     = "production"
}

variable "oidc_provider_arn" {
  description = "The account's GitHub sign-in provider. An account has only one."
  type        = string
}

variable "instance_arn" {
  description = "Server that releases go to."
  type        = string
}

variable "app_dir" {
  description = "Where the app is on the server."
  type        = string
}
