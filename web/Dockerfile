# Bina dari akar repo:  docker build -f web/Dockerfile -t anuar-isd-web .
FROM node:22-alpine
WORKDIR /app
COPY web/server.js web/package.json ./
COPY web/public ./public
# UI yang sama seperti app Android
COPY app/src/main/assets/hub.html ./public/hub.html
ENV NODE_ENV=production PORT=8080 TZ=Asia/Kuala_Lumpur
EXPOSE 8080
RUN mkdir -p /app/cache && chown node:node /app/cache
USER node
HEALTHCHECK --interval=60s --timeout=5s CMD wget -qO- http://127.0.0.1:8080/health || exit 1
CMD ["node", "server.js"]
