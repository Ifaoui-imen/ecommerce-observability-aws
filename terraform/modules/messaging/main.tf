# =====================================================
# Bus EventBridge
# =====================================================
resource "aws_cloudwatch_event_bus" "main" {
  name = var.bus_name
}

# =====================================================
# DLQ : la "quarantaine" (une par file)
# =====================================================
resource "aws_sqs_queue" "dlq" {
  for_each = toset(var.queues)

  name                      = "${each.key}-dlq"
  message_retention_seconds = 1209600 # 14 jours (maximum) : le temps d'analyser
  sqs_managed_sse_enabled   = true    # chiffrement géré par SQS
}

# =====================================================
# Files principales, reliées à leur DLQ
# =====================================================
resource "aws_sqs_queue" "main" {
  for_each = toset(var.queues)

  name                       = "${each.key}-queue"
  visibility_timeout_seconds = var.visibility_timeout
  sqs_managed_sse_enabled    = true

  redrive_policy = jsonencode({
    deadLetterTargetArn = aws_sqs_queue.dlq[each.key].arn
    maxReceiveCount     = var.max_receive_count
  })
}

# =====================================================
# Règles EventBridge (filtre sur source + detail-type)
# =====================================================
resource "aws_cloudwatch_event_rule" "rule" {
  for_each = var.rules

  name           = each.key
  event_bus_name = aws_cloudwatch_event_bus.main.name

  event_pattern = jsonencode({
    source        = [each.value.source]
    "detail-type" = each.value.detail_types
  })
}

# =====================================================
# Cibles : une par couple (règle, file)
# =====================================================
locals {
  # Transforme { règle = { targets = [a, b] } } en
  # { "règle.a" = { rule = règle, queue = a }, "règle.b" = {...} }
  rule_targets = merge([
    for rule_name, cfg in var.rules : {
      for q in cfg.targets : "${rule_name}.${q}" => { rule = rule_name, queue = q }
    }
  ]...)
}

resource "aws_cloudwatch_event_target" "to_sqs" {
  for_each = local.rule_targets

  rule           = aws_cloudwatch_event_rule.rule[each.value.rule].name
  event_bus_name = aws_cloudwatch_event_bus.main.name
  target_id      = each.value.queue
  arn            = aws_sqs_queue.main[each.value.queue].arn
}

# =====================================================
# Politique de file : autoriser EventBridge à écrire
# (sans elle, les messages sont perdus sans erreur visible)
# =====================================================
locals {
  # Pour chaque file : la liste des ARN des règles qui la ciblent
  queue_source_rules = {
    for q in var.queues : q => distinct([
      for k, t in local.rule_targets : aws_cloudwatch_event_rule.rule[t.rule].arn if t.queue == q
    ])
  }
}

resource "aws_sqs_queue_policy" "allow_eventbridge" {
  for_each = local.queue_source_rules

  queue_url = aws_sqs_queue.main[each.key].id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Sid       = "AllowEventBridgeRules"
      Effect    = "Allow"
      Principal = { Service = "events.amazonaws.com" }
      Action    = "sqs:SendMessage"
      Resource  = aws_sqs_queue.main[each.key].arn
      Condition = {
        ArnEquals = { "aws:SourceArn" = each.value } # seulement NOS règles
      }
    }]
  })
}