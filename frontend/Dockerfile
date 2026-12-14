# Build stage (node_modules is excluded via .dockerignore: it must be installed for Linux, not copied)
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

# Serve the built app and route /api and /insights to the backend services
FROM nginx:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/rentmove/browser /usr/share/nginx/html
EXPOSE 80
