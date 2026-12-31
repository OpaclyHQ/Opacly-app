import unittest

from seed_accounts import hash_password, verify_password


class PasswordHashTests(unittest.TestCase):
    def test_hashes_use_argon2id_with_independent_salts(self):
        first = hash_password("test-only-password")
        second = hash_password("test-only-password")
        self.assertTrue(first.startswith("$argon2id$v=19$m=65536,t=3,p=4$"))
        self.assertNotEqual(first, second)
        self.assertTrue(verify_password("test-only-password", first))
        self.assertFalse(verify_password("wrong-password", first))

    def test_rejects_non_argon2id_and_malformed_hashes(self):
        for stored in ("a" * 64, "$argon2i$v=19$invalid", "$argon2id$invalid", ""):
            with self.subTest(stored=stored):
                self.assertFalse(verify_password("test-only-password", stored))

    def test_rejects_empty_password_on_hash(self):
        with self.assertRaises(ValueError):
            hash_password("")


if __name__ == "__main__":
    unittest.main()
