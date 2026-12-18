<?php
// Uji sambungan & operasi asas PostgreSQL menggunakan PDO
$dsn = sprintf('pgsql:host=%s;port=%s;dbname=%s',
    getenv('PGHOST'), getenv('PGPORT') ?: 5432, getenv('PGDATABASE'));
$pdo = new PDO($dsn, getenv('PGUSER'), getenv('PGPASSWORD'), [
    PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
]);
echo "Sambung PostgreSQL OK, versi: " . $pdo->query('SELECT VERSION()')->fetchColumn() . PHP_EOL;

$pdo->exec('CREATE TABLE IF NOT EXISTS ujian_php (id SERIAL PRIMARY KEY, nota VARCHAR(100), dicipta TIMESTAMP DEFAULT CURRENT_TIMESTAMP)');
$stmt = $pdo->prepare('INSERT INTO ujian_php (nota) VALUES (?)');
$stmt->execute(['Rekod dari db_pgsql.php']);
$jumlah = $pdo->query('SELECT COUNT(*) FROM ujian_php')->fetchColumn();
echo "Rekod dalam ujian_php: {$jumlah}" . PHP_EOL;
