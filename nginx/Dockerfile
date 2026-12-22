FROM swaggerapi/swagger-ui:v5.20.2 AS ui
FROM python:3.13-alpine AS specs
COPY openapi.json split_openapi.py /work/
RUN python /work/split_openapi.py /work/openapi.json /out

FROM nginx:1.28-alpine
COPY --from=ui /usr/share/nginx/html/swagger-ui.css /usr/share/nginx/html/swagger/
COPY --from=ui /usr/share/nginx/html/swagger-ui-bundle.js /usr/share/nginx/html/swagger/
COPY --from=ui /usr/share/nginx/html/swagger-ui-standalone-preset.js /usr/share/nginx/html/swagger/
COPY --from=specs /out/ /usr/share/nginx/html/swagger/
COPY index.html /usr/share/nginx/html/swagger/
