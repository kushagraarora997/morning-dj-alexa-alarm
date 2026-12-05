# Infrastructure (`infra/`)

This directory will hold the AWS SAM (`template.yaml`) / CloudFormation definitions for:

- `recommender-lambda` + `EventBridge Scheduler` (2:00 AM IST daily cron)
- `alexa-lambda` (Private Alexa Skill endpoint)
- `MorningDjDailySlate` & `MorningDjTrackHistory` DynamoDB tables (**Provisioned Capacity** <= 25 RCU/WCU total for AWS Always Free Tier)
- CloudWatch Log Groups with **7-day retention**
- AWS SSM Parameter Store references (never committed secrets)

