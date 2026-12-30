# Build from the frontend folder: docker build -f deploy/web.Dockerfile --build-context deploy=deploy frontend
FROM node:24-slim AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM nginx:stable-alpine
# Security fixes released since the base image was built, then set up to run without root.
RUN apk upgrade --no-cache \
 && sed -i 's#^pid .*#pid /tmp/nginx.pid;#; /^user /d' /etc/nginx/nginx.conf \
 && chown -R 101:101 /etc/nginx/conf.d /var/cache/nginx
USER 101
COPY --from=deploy nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /src/dist /usr/share/nginx/html
ENV BACKEND_URL=http://backend:8080 NGINX_ENTRYPOINT_LOCAL_RESOLVERS=1
