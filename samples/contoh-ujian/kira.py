def jumlah_cukai(harga: float, kadar: float = 0.08) -> float:
    """Kira harga termasuk cukai (SST 8%)."""
    if harga < 0:
        raise ValueError("Harga tidak boleh negatif")
    return round(harga * (1 + kadar), 2)
