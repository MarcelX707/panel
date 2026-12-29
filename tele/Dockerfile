FROM python:3.13-alpine
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY servidor.py .
COPY static static
RUN apk add --no-cache tzdata
ENV DATA_DIR=/data PYTHONDONTWRITEBYTECODE=1
CMD ["python","servidor.py"]
