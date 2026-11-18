bind = "0.0.0.0:3001"
wsgi_app = "server:appStart()"
# The sensor threads own the GPIO pins, so there must be exactly one worker process.
workers = 1
threads = 4

def worker_abort(worker):
    print("worker_abort")
    worker.app.wsgi().cleanup()
