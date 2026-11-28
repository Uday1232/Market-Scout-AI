# Pinned multi-arch Node 20 Alpine for Mock Competitor
# Supports linux/amd64 and linux/arm64
FROM node:20.18.3-alpine3.21

WORKDIR /app

COPY package*.json ./
RUN npm install --omit=dev

COPY server.js ./

USER node

EXPOSE 4000

ENV PORT=4000
ENV MOCK_TOGGLE_TOKEN=change-me

CMD ["node", "server.js"]
