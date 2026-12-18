"""Contoh skrip Python ringkas."""
import platform
import sys
from datetime import datetime

nama = sys.argv[1] if len(sys.argv) > 1 else "Penguji"
print(f"Selamat datang, {nama}!")
print("Versi Python:", platform.python_version())
print("Masa:", datetime.now().strftime("%Y-%m-%d %H:%M:%S"))
