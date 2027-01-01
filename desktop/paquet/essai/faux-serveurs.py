"""Faux serveur Plex et faux GitHub, pour essayer les paquets sans compte ni version publiée.

faux-serveurs.py plex <film>                          http://127.0.0.1:32499
faux-serveurs.py github <paquet> <version> <certificat>   https://api.github.com, par /etc/hosts
"""
import hashlib, json, os, re, ssl, struct, sys, zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

TITRES = ["Les Marées hautes", "Une nuit à Brest", "Le Dernier Sémaphore", "Orage sur la plaine", "La Cabane", "Trois jours en mai",
          "Le Grand Détour", "Hiver bleu", "Minuit, quai 9", "Les Voisins", "Sable noir", "Le Phare"]
mode, fichier = sys.argv[1], sys.argv[2]


def film(i, complet=False):
    d = dict(ratingKey=str(i), key=f"/library/metadata/{i}", type="movie", title=TITRES[i], year=2005 + i, thumb=f"/t/{i}", art=f"/t/{i}",
             duration=60000, addedAt=1767000000 - i)
    if complet:
        d.update(summary="Un gardien de phare recueille une inconnue pendant la plus grande marée du siècle.", Media=[{
            "id": i + 1, "width": 1920, "height": 1080, "videoResolution": "1080", "videoCodec": "hevc", "audioCodec": "aac", "bitrate": 4000,
            "Part": [{"id": i + 1, "key": f"/library/parts/{i + 1}/film.mkv", "size": os.path.getsize(fichier)}]}])
    return d


def image(i):
    """PNG uni de 8 x 12 points, une couleur par film."""
    couleur = bytes([(i * 67) % 200 + 40, (i * 131) % 200 + 40, (i * 29) % 200 + 40])
    bloc = lambda nom, corps: struct.pack(">I", len(corps)) + nom + corps + struct.pack(">I", zlib.crc32(nom + corps))
    return (b"\x89PNG\r\n\x1a\n" + bloc(b"IHDR", struct.pack(">IIBBBBB", 8, 12, 8, 2, 0, 0, 0))
            + bloc(b"IDAT", zlib.compress((b"\0" + couleur * 8) * 12)) + bloc(b"IEND", b""))


class Reponse(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        print(self.command, self.path[:120], self.headers.get("Range") or "", flush=True)

    def envoie(self, corps, genre="application/json"):
        self.send_response(200)
        self.send_header("Content-Type", genre)
        self.send_header("Content-Length", str(len(corps)))
        self.end_headers()
        self.wfile.write(corps)

    def envoie_fichier(self):
        taille = os.path.getsize(fichier)
        m = re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range") or "")
        debut, fin = (int(m[1]), int(m[2] or taille - 1)) if m else (0, taille - 1)
        self.send_response(206 if m else 200)
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(fin - debut + 1))
        if m:
            self.send_header("Content-Range", f"bytes {debut}-{fin}/{taille}")
        self.end_headers()
        with open(fichier, "rb") as f:
            f.seek(debut)
            reste = fin - debut + 1
            try:
                while reste > 0:
                    bout = f.read(min(1 << 18, reste))
                    self.wfile.write(bout)
                    reste -= len(bout)
            except OSError:
                self.close_connection = True

    def do_GET(self):
        self.github() if mode == "github" else self.plex()

    def github(self):
        if not self.path.startswith("/repos/"):
            return self.envoie_fichier()
        with open(fichier, "rb") as f:
            empreinte = hashlib.sha256(f.read()).hexdigest()
        nom = "homing-mac.dmg"
        self.envoie(json.dumps([{"tag_name": "v" + sys.argv[3], "body": "* Essai de mise à jour", "assets": [{
            "name": nom, "size": os.path.getsize(fichier), "digest": "sha256:" + empreinte,
            "browser_download_url": "https://api.github.com/" + nom}]}]).encode())

    def plex(self):
        u = urlparse(self.path)
        if u.path.startswith("/photo"):
            return self.envoie(image(int(re.findall(r"\d+", parse_qs(u.query)["url"][0])[0])), "image/png")
        if u.path.endswith(".mkv"):
            return self.envoie_fichier()
        c = {"size": 0}
        fiche = re.match(r"/library/metadata/(\d+)$", u.path)
        if fiche:
            c = {"size": 1, "Metadata": [film(int(fiche[1]), True)]}
        elif u.path.endswith("/library/sections"):
            c = {"size": 1, "Directory": [{"key": "1", "title": "Films", "type": "movie"}]}
        elif u.path.endswith("/all") or "recentlyAdded" in u.path:
            c = {"size": len(TITRES), "totalSize": len(TITRES), "Metadata": [film(i) for i in range(len(TITRES))]}
        self.envoie(json.dumps({"MediaContainer": c}).encode())


if mode == "github":
    serveur = ThreadingHTTPServer(("127.0.0.1", 443), Reponse)
    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.load_cert_chain(sys.argv[4])
    serveur.socket = tls.wrap_socket(serveur.socket, server_side=True)
else:
    serveur = ThreadingHTTPServer(("127.0.0.1", 32499), Reponse)
serveur.serve_forever()
