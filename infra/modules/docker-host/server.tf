data "aws_region" "current" {}
data "aws_caller_identity" "current" {}

data "aws_ami" "ubuntu" {
  most_recent = true
  owners      = ["099720109477"] # Canonical

  filter {
    name   = "name"
    values = ["ubuntu/images/hvm-ssd-gp3/ubuntu-noble-24.04-amd64-server-*"]
  }
}

locals {
  settings_parameter = "/${var.name}/env"
  app_dir            = "/opt/${var.name}"
  metric_namespace   = var.name
}

resource "aws_instance" "this" {
  ami                    = data.aws_ami.ubuntu.id
  instance_type          = var.instance_type
  subnet_id              = aws_subnet.public.id
  vpc_security_group_ids = [aws_security_group.web.id]
  iam_instance_profile   = aws_iam_instance_profile.server.name

  user_data = templatefile("${path.module}/user-data.sh.tftpl", {
    app_dir            = local.app_dir
    backup_bucket      = aws_s3_bucket.backups.bucket
    health_url         = "https://${var.site_domain}${var.health_path}"
    metric_namespace   = local.metric_namespace
    region             = data.aws_region.current.region
    repository_url     = var.repository_url
    settings_parameter = local.settings_parameter
  })

  root_block_device {
    volume_type = "gp3"
    volume_size = var.disk_gb
    encrypted   = true
  }

  metadata_options {
    http_tokens = "required"
    # One hop keeps containers from reading the server's AWS permissions.
    http_put_response_hop_limit = 1
  }

  # A new t3 server starts with no saved-up CPU time. With "standard" it would
  # run at a fifth of its speed during setup and the first release. "unlimited"
  # costs extra only when the average over a day is above that fifth. An alarm
  # reports it.
  dynamic "credit_specification" {
    for_each = startswith(var.instance_type, "t") ? [1] : []
    content {
      cpu_credits = "unlimited"
    }
  }

  tags        = { Name = var.name }
  volume_tags = { Name = var.name }

  lifecycle {
    # The database lives on this disk. A newer Ubuntu image or an edited start
    # script must not replace the server and lose it.
    ignore_changes = [ami, user_data]
  }

  # The first start needs the network and its permissions.
  depends_on = [
    aws_route_table_association.public,
    aws_vpc_security_group_egress_rule.all,
    aws_iam_role_policy.server,
    aws_iam_role_policy_attachment.ssm,
  ]
}

resource "aws_eip" "this" {
  domain   = "vpc"
  instance = aws_instance.this.id
  tags     = { Name = var.name }
}

resource "aws_iam_role" "server" {
  name = "${var.name}-server"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Action    = "sts:AssumeRole"
      Principal = { Service = "ec2.amazonaws.com" }
    }]
  })
}

resource "aws_iam_instance_profile" "server" {
  name = "${var.name}-server"
  role = aws_iam_role.server.name
}

# Lets Systems Manager reach the server, for releases and for a shell.
resource "aws_iam_role_policy_attachment" "ssm" {
  role       = aws_iam_role.server.name
  policy_arn = "arn:aws:iam::aws:policy/AmazonSSMManagedInstanceCore"
}

resource "aws_iam_role_policy" "server" {
  name = "app"
  role = aws_iam_role.server.id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid      = "ReadSettings"
        Effect   = "Allow"
        Action   = "ssm:GetParameter"
        Resource = "arn:aws:ssm:${data.aws_region.current.region}:${data.aws_caller_identity.current.account_id}:parameter${local.settings_parameter}"
      },
      {
        # Write only: a break-in on the server cannot read or delete old copies.
        Sid      = "SaveBackups"
        Effect   = "Allow"
        Action   = "s3:PutObject"
        Resource = "${aws_s3_bucket.backups.arn}/*"
      },
      {
        Sid       = "SendMetrics"
        Effect    = "Allow"
        Action    = "cloudwatch:PutMetricData"
        Resource  = "*"
        Condition = { StringEquals = { "cloudwatch:namespace" = local.metric_namespace } }
      },
    ]
  })
}
