FROM node:20-alpine

WORKDIR /app

COPY package*.json ./
RUN npm install --omit=dev

COPY server.js ./

USER node

EXPOSE 4000

ENV PORT=4000
ENV MOCK_TOGGLE_TOKEN=change-me

CMD ["node", "server.js"]
