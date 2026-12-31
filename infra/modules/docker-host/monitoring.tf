# Stays inside CloudWatch's free amounts (10 metrics, 10 alarms): the server
# sends five metrics of its own, and there are at most six alarms.
resource "aws_sns_topic" "alerts" {
  name = "${var.name}-alerts"
}

resource "aws_sns_topic_subscription" "email" {
  topic_arn = aws_sns_topic.alerts.arn
  protocol  = "email"
  endpoint  = var.alert_email
}

locals {
  alarms = merge(
    {
      site-down = {
        description = "The public address stopped answering, or the server stopped reporting."
        namespace   = local.metric_namespace
        metric      = "SiteUp"
        statistic   = "Maximum"
        comparison  = "LessThanThreshold"
        threshold   = 1
        periods     = 5
        missing     = "breaching"
      }
      memory-high = {
        description = "Memory has been nearly full for 15 minutes."
        namespace   = local.metric_namespace
        metric      = "mem_used_percent"
        statistic   = "Average"
        comparison  = "GreaterThanThreshold"
        threshold   = 90
        periods     = 15
        missing     = "missing"
      }
      swap-high = {
        description = "The server is leaning on its disk because memory ran out."
        namespace   = local.metric_namespace
        metric      = "swap_used_percent"
        statistic   = "Average"
        comparison  = "GreaterThanThreshold"
        threshold   = 50
        periods     = 15
        missing     = "missing"
      }
      disk-high = {
        description = "The disk is filling up."
        namespace   = local.metric_namespace
        metric      = "disk_used_percent"
        statistic   = "Average"
        comparison  = "GreaterThanThreshold"
        threshold   = 80
        periods     = 15
        missing     = "missing"
      }
      server-check = {
        description = "AWS says the server itself is unhealthy."
        namespace   = "AWS/EC2"
        metric      = "StatusCheckFailed"
        statistic   = "Maximum"
        comparison  = "GreaterThanThreshold"
        threshold   = 0
        periods     = 5
        missing     = "missing"
      }
    },
    startswith(var.instance_type, "t") ? {
      cpu-costs-extra = {
        description = "The server is so busy that AWS charges extra for CPU time."
        namespace   = "AWS/EC2"
        metric      = "CPUSurplusCreditsCharged"
        statistic   = "Maximum"
        comparison  = "GreaterThanThreshold"
        threshold   = 0
        periods     = 15
        missing     = "missing"
      }
    } : {}
  )
}

resource "aws_cloudwatch_metric_alarm" "this" {
  for_each = local.alarms

  alarm_name          = "${var.name}-${each.key}"
  alarm_description   = each.value.description
  namespace           = each.value.namespace
  metric_name         = each.value.metric
  dimensions          = { InstanceId = aws_instance.this.id }
  statistic           = each.value.statistic
  comparison_operator = each.value.comparison
  threshold           = each.value.threshold
  period              = 60
  evaluation_periods  = each.value.periods
  treat_missing_data  = each.value.missing
  alarm_actions       = [aws_sns_topic.alerts.arn]
  ok_actions          = [aws_sns_topic.alerts.arn]
}
