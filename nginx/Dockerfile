FROM swaggerapi/swagger-ui:v5.20.2 AS ui
FROM nginx:1.28-alpine
COPY --from=ui /usr/share/nginx/html/swagger-ui.css /usr/share/nginx/html/swagger/
COPY --from=ui /usr/share/nginx/html/swagger-ui-bundle.js /usr/share/nginx/html/swagger/
COPY index.html openapi.json /usr/share/nginx/html/swagger/
