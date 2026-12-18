-- Contoh skrip PostgreSQL: jadual, fungsi plpgsql, pertanyaan
DROP TABLE IF EXISTS pesanan;
DROP TABLE IF EXISTS pelanggan;

CREATE TABLE pelanggan (
    id SERIAL PRIMARY KEY,
    nama VARCHAR(100) NOT NULL,
    emel VARCHAR(150) UNIQUE
);

CREATE TABLE pesanan (
    id SERIAL PRIMARY KEY,
    pelanggan_id INT NOT NULL REFERENCES pelanggan(id),
    jumlah NUMERIC(10,2) NOT NULL
);

CREATE OR REPLACE FUNCTION jumlah_pelanggan(pid INT) RETURNS NUMERIC AS $$
BEGIN
    RETURN (SELECT COALESCE(SUM(jumlah), 0) FROM pesanan WHERE pelanggan_id = pid);
END;
$$ LANGUAGE plpgsql;

INSERT INTO pelanggan (nama, emel) VALUES ('Ali', 'ali@contoh.my'), ('Siti', 'siti@contoh.my');
INSERT INTO pesanan (pelanggan_id, jumlah) VALUES (1, 120.50), (1, 30.00), (2, 99.90);

SELECT nama, jumlah_pelanggan(id) AS jumlah FROM pelanggan ORDER BY id;
