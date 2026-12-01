FROM node:22-alpine
WORKDIR /app
ENV NODE_ENV=production
COPY package.json ./
COPY server.js ./
USER node
EXPOSE 10000
CMD ["npm", "start"]
