FROM mcr.microsoft.com/oss/nginx/nginx:1.15.9-alpine

COPY nginx/default.conf /etc/nginx/conf.d/default.conf
COPY dist /usr/share/nginx/html

EXPOSE 80
