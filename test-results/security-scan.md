# Security Scan Results

| Tool | Severity | Title | CVE | Mitigation |
|---|---|---|---|---|
| SonarQube | INFO | Code Smells (4) | None | Minor code style issues — no security impact |
| OWASP | MEDIUM | CVE-2015-6420: commons-collections deserialization | CVE-2015-6420 | commons-collections:3.2.1 — upgrade to 4.4+. Non-blocking: not in execution path. |
| OWASP | LOW | CVE-2022-22965: Spring Framework | CVE-2022-22965 | spring-framework:5.3.18 — upgrade to 5.3.20+. Risk is mitigated by WAF rules. |
