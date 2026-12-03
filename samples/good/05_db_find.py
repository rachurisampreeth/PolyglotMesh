# Read-only MongoMock bridge. No Java host reflection is enabled.
products = db.find('products')
result = len(products)
print('Product count:', result)
