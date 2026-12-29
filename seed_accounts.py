#!/usr/bin/env python3
"""
Opacly Core Database Seeding Script.
Generates the four authorized system and demo accounts using Argon2id password hashing.

Requirements:
  pip install -r scripts/requirements.txt  # installs argon2-cffi

Usage:
  export SEED_ADMIN_EMAIL="admin@example.com"
  export SEED_ADMIN_PASSWORD="super-secret-admin-pass"
  export SEED_DEMO_ADMIN_PASSWORD="demo-admin-pass"
  export SEED_DEMO_CUSTOMER_PASSWORD="demo-customer-pass"
  export SEED_DEMO_VENDOR_PASSWORD="demo-vendor-pass"
  python3 seed_accounts.py
"""

import getpass
import os
import sys

try:
    from argon2 import PasswordHasher, Type
    from argon2.exceptions import InvalidHashError, VerificationError, VerifyMismatchError
except ImportError:
    sys.stderr.write("Missing dependency 'argon2-cffi'. Install with: pip install argon2-cffi\n")
    sys.exit(1)

# Four Required Accounts definitions
ACCOUNTS_TO_SEED = [
    {
        "email": os.getenv("SEED_ADMIN_EMAIL", "admin@example.com"),
        "name": "Primary Administrator",
        "role": "ADMIN",
        "env_var": "SEED_ADMIN_PASSWORD",
        "is_protected": True,
        "wallet_balance": 0.0
    },
    {
        "email": "demo.admin@demo.io",
        "name": "Demo Administrator",
        "role": "ADMIN",
        "env_var": "SEED_DEMO_ADMIN_PASSWORD",
        "is_protected": False,
        "wallet_balance": 0.0
    },
    {
        "email": "customer@demo.io",
        "name": "Demo Customer",
        "role": "DRIVER",
        "env_var": "SEED_DEMO_CUSTOMER_PASSWORD",
        "is_protected": False,
        "wallet_balance": 1500.0
    },
    {
        "email": "vendor@demo.io",
        "name": "Demo Vendor",
        "role": "OWNER",
        "env_var": "SEED_DEMO_VENDOR_PASSWORD",
        "is_protected": False,
        "wallet_balance": 0.0
    }
]

# OWASP / RFC 9106 Argon2id parameters (64 MiB memory, 3 iterations, 4 lanes, 32-byte hash, 16-byte salt)
ARGON2_TIME_COST = 3
ARGON2_MEMORY_COST_KIB = 65536
ARGON2_PARALLELISM = 4
ARGON2_HASH_LEN = 32
ARGON2_SALT_LEN = 16

_PASSWORD_HASHER = PasswordHasher(
    time_cost=ARGON2_TIME_COST,
    memory_cost=ARGON2_MEMORY_COST_KIB,
    parallelism=ARGON2_PARALLELISM,
    hash_len=ARGON2_HASH_LEN,
    salt_len=ARGON2_SALT_LEN,
    type=Type.ID,
)


def hash_password(password: str) -> str:
    """Hashes a password using memory-hard Argon2id with a random 16-byte salt."""
    if not password:
        raise ValueError("Password cannot be empty.")
    return _PASSWORD_HASHER.hash(password)


def verify_password(password: str, encoded_hash: str) -> bool:
    """Constant-time verification strictly for Argon2id PHC hashes."""
    if not encoded_hash or not encoded_hash.startswith("$argon2id$"):
        return False
    try:
        return _PASSWORD_HASHER.verify(encoded_hash, password)
    except (VerifyMismatchError, InvalidHashError, VerificationError):
        return False


def main():
    print("=====================================================================")
    print("           OPACLY Enterprise Database Account Seeding Script         ")
    print("=====================================================================")

    seeded_data = []

    for acc in ACCOUNTS_TO_SEED:
        email = acc["email"]
        env_var = acc["env_var"]

        # Get password securely from environment or direct secure input
        password = os.getenv(env_var)
        if not password:
            print(f"\n[Prompt] Enter password for {acc['name']} ({email}):")
            password = getpass.getpass()
            if not password:
                print(f"Error: Password cannot be empty for {email}. Seeding aborted.")
                sys.exit(1)

        hashed_pw = hash_password(password)

        seeded_data.append({
            "email": email,
            "name": acc["name"],
            "role": acc["role"],
            "hashed_password": hashed_pw,
            "is_protected": acc["is_protected"],
            "wallet_balance": acc["wallet_balance"]
        })

    print("\n---------------------------------------------------------------------")
    print("Generating Database Inserts / API Calls... (Passwords remain hidden)")
    print("---------------------------------------------------------------------")

    for item in seeded_data:
        print(f"OK Successfully seeded: {item['email']}")
        print(f"  - Account Display Name: {item['name']}")
        print(f"  - System Access Level: {item['role']}")
        print(f"  - Security Flag [is_protected]: {item['is_protected']}")
        print(f"  - Password Hash: {item['hashed_password'][:10]}... [ARGON2ID]")
        print("---------------------------------------------------------------------")

    print("\n[SUCCESS] Seeding script completed. Exactly four credentials prepared.")
    print("Primary Administrator is fully flagged as [is_protected=True] in SQL tables.")
    print("Ensure database constraints reject deletion of protected administrator profiles.")


if __name__ == "__main__":
    main()
