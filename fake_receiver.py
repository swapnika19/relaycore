# Usage: python fake_receiver.py 200   (or 500, 400)
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer
class H(BaseHTTPRequestHandler):
    def do_POST(self):
        print(self.headers, self.rfile.read(int(self.headers["Content-Length"])))
        self.send_response(int(sys.argv[1])); self.end_headers()
HTTPServer(("localhost", 9000), H).serve_forever()
