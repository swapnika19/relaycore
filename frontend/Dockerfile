FROM node:22-alpine AS build

WORKDIR /app

COPY package*.json ./
RUN npm ci

COPY . .
RUN npm run build

FROM nginx:alpine

ENV NGINX_ENVSUBST_FILTER="^(BACKEND_URL|API_KEY)$"

COPY --from=build /app/dist /usr/share/nginx/html
RUN test -f /usr/share/nginx/html/index.html

COPY nginx.conf.template /etc/nginx/templates/default.conf.template

EXPOSE 80
