FROM python:3.12-slim

WORKDIR /app
COPY pyproject.toml ./
COPY src ./src
RUN python -m pip install --no-cache-dir .

CMD ["python", "-c", "import worker; print('Taskmaster worker package is installed')"]
