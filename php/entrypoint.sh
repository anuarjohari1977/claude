#!/bin/bash
# Lindungi pelayan pratonton dengan log masuk yang sama seperti portal
set -e
rm -f /etc/apache2/testlab-auth.conf
if [ "${PREVIEW_AUTH:-true}" = "true" ] && [ -n "${PORTAL_PASSWORD}" ]; then
  htpasswd -bc /etc/apache2/.htpasswd "${PORTAL_USER:-admin}" "${PORTAL_PASSWORD}" >/dev/null 2>&1
  cat > /etc/apache2/testlab-auth.conf <<CONF
<Location />
    AuthType Basic
    AuthName "AnuarJohari_TestLAB Preview"
    AuthUserFile /etc/apache2/.htpasswd
    Require valid-user
</Location>
CONF
fi
unset PORTAL_PASSWORD
exec docker-php-entrypoint "$@"
