# Recommended JetsamTorrents organization security baseline

This document is a recommendation only. It does not change GitHub organization settings.

- Require two-factor authentication for every organization member.
- Restrict repository creation to organization owners.
- Set the default repository permission to None.
- Require approval for outside collaborators and third-party GitHub App access.
- Enable secret scanning and push protection where available.
- Enable Dependabot alerts and security updates.
- Protect the default branch: pull requests required, at least one approval, stale approvals dismissed, required CI checks, force pushes disabled, deletion disabled.
- Keep Actions permissions read-only by default; grant contents: write only to release workflows.
- Pin third-party Actions to full commit SHAs before production use.
