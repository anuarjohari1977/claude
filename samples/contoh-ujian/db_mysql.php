<?php
// Uji sambungan & operasi asas MySQL menggunakan PDO
$dsn = sprintf('mysql:host=%s;port=%s;dbname=%s;charset=utf8mb4',
    getenv('MYSQL_HOST'), getenv('MYSQL_PORT') ?: 3306, getenv('MYSQL_DATABASE'));
$pdo = new PDO($dsn, getenv('MYSQL_USER'), getenv('MYSQL_PASSWORD'), [
    PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
]);
echo "Sambung MySQL OK, versi: " . $pdo->query('SELECT VERSION()')->fetchColumn() . PHP_EOL;

$pdo->exec('CREATE TABLE IF NOT EXISTS ujian_php (id INT AUTO_INCREMENT PRIMARY KEY, nota VARCHAR(100), dicipta TIMESTAMP DEFAULT CURRENT_TIMESTAMP)');
$stmt = $pdo->prepare('INSERT INTO ujian_php (nota) VALUES (?)');
$stmt->execute(['Rekod dari db_mysql.php']);
$jumlah = $pdo->query('SELECT COUNT(*) FROM ujian_php')->fetchColumn();
echo "Rekod dalam ujian_php: {$jumlah}" . PHP_EOL;
