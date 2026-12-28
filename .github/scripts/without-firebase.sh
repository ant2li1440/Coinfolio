#!/usr/bin/env bash
# Names a Firebase project that does not exist, so that the checks of security.yml can build without the real one.
set -euo pipefail
cat > app/google-services.json <<'JSON'
{"project_info": {"project_number": "0", "project_id": "none"}, "configuration_version": "1", "client": [{
  "client_info": {"mobilesdk_app_id": "1:0:android:0", "android_client_info": {"package_name": "com.coinfolio.portfolio"}},
  "oauth_client": [{"client_id": "0-none.apps.googleusercontent.com", "client_type": 3}],
  "api_key": [{"current_key": "none"}],
  "services": {"appinvite_service": {"other_platform_oauth_client": []}}}]}
JSON
