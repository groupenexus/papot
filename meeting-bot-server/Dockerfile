FROM mcr.microsoft.com/playwright:v1.48.0-jammy

RUN apt-get update && apt-get install -y pulseaudio ffmpeg && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY package.json ./
RUN npm install

COPY server.js ./
EXPOSE 8080

CMD pulseaudio -D --exit-idle-time=-1 && node server.js
