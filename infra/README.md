# AWS setup

Terraform files that put AtlasWatch on one AWS server, release it from GitHub, and send an email when something breaks. **Nothing here has run on a real AWS account yet.** "How it was checked" lists what was tried instead.

## What it creates

| Part | What it does |
|---|---|
| EC2 server | Ubuntu 24.04 with Docker. Runs the same containers as `docker-compose.prod.yml` |
| Network | Only ports 80 and 443 are open. There is no SSH port |
| Sign-in for GitHub | GitHub gets a short-lived token, so no AWS key is stored there. Only `main` of this repository can use it, and only to release a commit |
| S3 bucket | A database copy every night, kept 30 days. The server can add copies but not read or delete them |
| CloudWatch | Emails you when the site is down, memory, swap or disk is nearly full, or the server is unhealthy |
| Budget | Emails you at 50, 80 and 100% of the monthly amount, counted before credits |

A release goes: push to `main`, tests pass, GitHub builds the images, AWS tells the server to run `deploy/release.sh`, and the server starts them. If the new version is not healthy within five minutes, the previous one is started again. Database changes are not undone, so a copy is saved before each release.

`modules/docker-host` is the server and `modules/github-deploy` is the release permission. Another app can use both: call them again with its own name and repository. [Relay](https://github.com/YohanK-10/Relay) has its own copy of both modules and its own scripts, so change both copies. With Relay in the same account, raise `monthly_budget_usd` to about 60, because the budget counts the whole account. Two apps on one server would also have to share one Caddy, because only one program can use ports 80 and 443. That is not built.

## First setup

The free plan's six months start when the account is opened, so have the domain, the email provider and the TMDB token ready first.

1. Open the AWS account on the **free plan** and turn on two-step sign-in. Don't turn on AWS Organizations, Control Tower or IAM Identity Center: AWS then moves the account to the paid plan.
2. Install Terraform and the AWS CLI, and sign in with `aws login`.
3. In `infra/atlaswatch`, copy `terraform.tfvars.example` to `terraform.tfvars` and fill it in.
4. Copy `deploy/env.example` to `deploy/.env`, fill it in, and store it in AWS. Do this from the repository root, in the same region as the server:

   ```
   aws ssm put-parameter --region eu-central-1 --name /atlaswatch/env --type SecureString --value file://deploy/.env
   ```

   Terraform never sees these values. After changing one, run it again with `--overwrite` and release again.
5. Create the server:

   ```
   terraform init
   terraform apply
   ```

6. Point the domain's A record at `public_ip`, and confirm the email from AWS about alerts.
7. In GitHub, create an environment called `production` that only `main` can use. Add the five values from `github_variables` as repository variables. Until `AWS_DEPLOY_ROLE_ARN` exists, GitHub skips the release.
8. Run the CI workflow on `main` again. The first time, the release fails because the new images are private. Make both packages public on GitHub (they contain only the public code), then run the failed job again.
9. Follow the [deployment checklist](../docs/operations/deployment-verification.md).

Keep `terraform.tfstate`. It is Terraform's record of what it created, and Git ignores it.

## Looking inside the server

`aws ssm start-session --target <instance id>` opens a shell. Then:

```
cd /opt/atlaswatch
sudo deploy/compose.sh ps
sudo deploy/compose.sh logs --tail 100 backend
```

## Moving to a cheaper host

The free plan ends after six months, or earlier when the credits run out. AWS then suspends the account, and the site goes offline. Move about two weeks before that:

1. Rent an Ubuntu 24.04 server with ports 80 and 443 open.
2. On it: clone the repository to `/opt/atlaswatch`, run `sudo deploy/bootstrap.sh`, and copy `deploy/.env` over.
3. Run `sudo deploy/release.sh <commit>` with the commit that is online now. This creates an empty site.
4. Stop the old backend (`deploy/compose.sh stop backend`), take a last copy with `deploy/backup.sh`, and load it on the new server as that script explains. The new database must be empty: stop the new backend, then drop and create the database first.
5. Point the domain at the new server. Everyone has to sign in again.
6. In `.github/workflows/deploy.yml`, replace the two AWS steps with an SSH command that runs `deploy/release.sh`.
7. Download anything you need from S3, then run `terraform destroy`. Empty the bucket first.

Only the CloudWatch alarms and the nightly S3 copy stay behind, so set up replacements.

## Cost

Frankfurt list prices on 31 December 2026, before tax: a `t3.small` server is about $17.50 a month, its public address $3.65 and its 30 GB disk $2.86, so about **$24 a month**. The metrics and alarms stay within CloudWatch's free amounts. If the server is busier than a fifth of its CPU on average over a day, AWS adds $0.05 per extra CPU hour, and an alarm reports it.

## How it was checked

- `terraform validate`, and the tests in `atlaswatch/tests`, which use made-up AWS answers.
- `terraform apply` against [Moto](https://github.com/getmoto/moto), a pretend AWS. The budget was left out, because Moto doesn't support its email part.
- `deploy/bootstrap.sh`, twice, in an Ubuntu 24.04 container. Starting services and turning on swap were faked.
- `deploy/release.sh` with real containers: a good release, then a broken one that went back by itself. Downloading the published images was skipped, because none exist yet.
- The containers inside a shared limit of 1.5 GB and two CPU cores, about what a 2 GB server leaves for them: no memory pressure and no failed requests with 300 visitors at once. Most pages took 0.1 seconds or less with 50 visitors, and up to several seconds with 300, because the CPU was full.

Not checked: a real AWS account, whether the free plan allows Systems Manager, the GitHub workflow from start to end, and filling an empty database on a small server.
