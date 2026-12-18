-- Contoh skrip MySQL: cipta jadual, isi data, uji pertanyaan
DROP TABLE IF EXISTS pesanan;
DROP TABLE IF EXISTS pelanggan;

CREATE TABLE pelanggan (
    id INT AUTO_INCREMENT PRIMARY KEY,
    nama VARCHAR(100) NOT NULL,
    emel VARCHAR(150) UNIQUE
) ENGINE=InnoDB;

CREATE TABLE pesanan (
    id INT AUTO_INCREMENT PRIMARY KEY,
    pelanggan_id INT NOT NULL,
    jumlah DECIMAL(10,2) NOT NULL,
    FOREIGN KEY (pelanggan_id) REFERENCES pelanggan(id)
) ENGINE=InnoDB;

INSERT INTO pelanggan (nama, emel) VALUES ('Ali', 'ali@contoh.my'), ('Siti', 'siti@contoh.my');
INSERT INTO pesanan (pelanggan_id, jumlah) VALUES (1, 120.50), (1, 30.00), (2, 99.90);

SELECT p.nama, COUNT(o.id) AS bil_pesanan, SUM(o.jumlah) AS jumlah
FROM pelanggan p LEFT JOIN pesanan o ON o.pelanggan_id = p.id
GROUP BY p.id, p.nama;
