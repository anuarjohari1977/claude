import pytest

from kira import jumlah_cukai


def test_cukai_lalai():
    assert jumlah_cukai(100) == 108.0


def test_cukai_sifar():
    assert jumlah_cukai(50, 0) == 50.0


def test_harga_negatif():
    with pytest.raises(ValueError):
        jumlah_cukai(-1)
