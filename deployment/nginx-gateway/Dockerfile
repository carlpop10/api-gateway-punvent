FROM owasp/modsecurity-crs:4.30.0-nginx-202611190211

COPY --chown=nginx:nginx rate-limit.conf.template /etc/nginx/templates/conf.d/00-rate-limit.conf.template
COPY --chown=nginx:nginx default.conf.template /etc/nginx/templates/conf.d/default.conf.template
COPY --chown=nginx:nginx proxy_backend_dynamic.conf /etc/nginx/includes/proxy_backend_dynamic.conf
COPY --chown=nginx:nginx REQUEST-900-PUNVENT-EXCLUSIONS.conf /etc/modsecurity.d/owasp-crs/rules/REQUEST-900-PUNVENT-EXCLUSIONS.conf

EXPOSE 8080 8443
