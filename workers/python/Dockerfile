FROM python:3.15-slim

WORKDIR /app

COPY requirements.txt ./
RUN python -m pip install --no-cache-dir --require-hashes -r requirements.txt

COPY pyproject.toml ./
COPY src ./src
RUN python -m pip install --no-cache-dir --no-deps --no-build-isolation .

RUN groupadd --system worker && useradd --system --gid worker worker
USER worker

CMD ["python", "-c", "import worker; print('Taskmaster worker package is installed')"]
